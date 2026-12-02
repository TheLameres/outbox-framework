package io.txbox.consumer.rabbitmq.starter.config;

import io.txbox.consumer.jpa.repository.InboxJpaRepository;
import io.txbox.consumer.jpa.store.JpaInboxStore;
import io.txbox.consumer.kafka.configuration.InboxConfiguration;
import io.txbox.consumer.kafka.configuration.InboxKafkaConfiguration;
import io.txbox.consumer.kafka.dispatcher.InboxEventDispatcher;
import io.txbox.consumer.rabbitmq.listener.InboxRabbitListener;
import io.txbox.consumer.rabbitmq.starter.registrar.InboxRabbitListenerRegistrar;
import io.txbox.consumer.store.InboxStore;
import io.txbox.jpa.SharedJpaAutoConfiguration;
import org.springframework.amqp.AmqpRejectAndDontRequeueException;
import org.springframework.amqp.core.Binding;
import org.springframework.amqp.core.BindingBuilder;
import org.springframework.amqp.core.Queue;
import org.springframework.amqp.core.QueueBuilder;
import org.springframework.amqp.core.TopicExchange;
import org.springframework.amqp.rabbit.config.RetryInterceptorBuilder;
import org.springframework.amqp.rabbit.config.SimpleRabbitListenerContainerFactory;
import org.springframework.amqp.rabbit.config.StatelessRetryOperationsInterceptor;
import org.springframework.amqp.rabbit.connection.ConnectionFactory;
import org.springframework.amqp.rabbit.listener.RabbitListenerEndpointRegistry;
import org.springframework.amqp.rabbit.retry.RejectAndDontRequeueRecoverer;
import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.boot.autoconfigure.condition.ConditionalOnClass;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.boot.data.jpa.autoconfigure.DataJpaRepositoriesAutoConfiguration;
import org.springframework.boot.hibernate.autoconfigure.HibernateJpaAutoConfiguration;
import org.springframework.context.ApplicationContext;
import org.springframework.context.annotation.Bean;
import org.springframework.messaging.handler.annotation.support.DefaultMessageHandlerMethodFactory;
import tools.jackson.databind.ObjectMapper;

import java.util.List;

/**
 * Spring Boot auto-configuration для RabbitMQ consumer-side (inbox).
 *
 * <p>Регистрирует JPA store, диспетчер, {@link InboxRabbitListener} с контейнером
 * (retry-интерцептор, reject без requeue) и топологию: очередь (имя = routing key)
 * с DLX и single-active-consumer, DLX {@code txbox.dlx}, DLQ {@code <очередь>.dlq}
 * (design.md D5–D6).
 */
@AutoConfiguration(after = {
        HibernateJpaAutoConfiguration.class,
        DataJpaRepositoriesAutoConfiguration.class,
        SharedJpaAutoConfiguration.class
})
@ConditionalOnClass(ConnectionFactory.class)
@EnableConfigurationProperties(RabbitMqInboxProperties.class)
public class RabbitMqInboxAutoConfiguration {

    @Bean
    public InboxStore inboxStore(InboxJpaRepository repository) {
        return new JpaInboxStore(repository);
    }

    @Bean
    public InboxEventDispatcher inboxEventDispatcher(ApplicationContext context,
                                                     ObjectMapper objectMapper,
                                                     RabbitMqInboxProperties properties) {
        return new InboxEventDispatcher(context, objectMapper, inboxConfiguration(properties));
    }

    @Bean
    public InboxRabbitListener inboxRabbitListener(InboxStore store,
                                                   InboxEventDispatcher dispatcher) {
        return new InboxRabbitListener(store, dispatcher);
    }

    /**
     * Контейнер inbox-слушателя: retry с backoff (design.md D5) и явный
     * reject без requeue — иначе исчерпавшее попытки сообщение вернулось бы
     * в очередь вместо DLQ (дефолт spring-rabbit — requeue).
     */
    @Bean(name = "inboxRabbitListenerContainerFactory")
    public SimpleRabbitListenerContainerFactory inboxRabbitListenerContainerFactory(
            ConnectionFactory connectionFactory,
            RabbitMqInboxProperties properties) {
        var factory = new SimpleRabbitListenerContainerFactory();
        factory.setConnectionFactory(connectionFactory);
        factory.setDefaultRequeueRejected(false);
        factory.setAdviceChain(inboxRetryInterceptor(properties.retry()));
        return factory;
    }

    /**
     * shortcut: нет per-message TTL retry-очередей — повторы в памяти консьюмера;
     * убирать при необходимости отложенного retry без блокировки очереди (см. design.md D5).
     */
    private static StatelessRetryOperationsInterceptor inboxRetryInterceptor(RabbitMqInboxProperties.Retry retry) {
        return RetryInterceptorBuilder.stateless()
                .configureRetryPolicy(policy -> policy
                        // max-attempts — общее число попыток, maxRetries — число ПОВТОРОВ
                        .maxRetries(retry.maxAttempts() - 1L)
                        .delay(retry.initialInterval())
                        .multiplier(retry.multiplier())
                        .maxDelay(retry.maxInterval())
                        // Fatal (markFailed + reject) не ретраим: иначе после коммита TX
                        // сообщение ушло бы на повторную обработку вместо DLQ.
                        .excludes(AmqpRejectAndDontRequeueException.class))
                // Без recoverer'а дефолтный дропает сообщение и возвращается нормально —
                // контейнер ACK'ает мимо DLQ. RejectAndDontRequeueRecoverer превращает
                // исчерпание попыток и Fatal в reject без requeue → DLX → DLQ.
                .recoverer(new RejectAndDontRequeueRecoverer())
                .build();
    }

    @Bean
    public DefaultMessageHandlerMethodFactory rabbitMessageHandlerMethodFactory() {
        return new DefaultMessageHandlerMethodFactory();
    }

    @Bean
    public InboxRabbitListenerRegistrar inboxRabbitListenerRegistrar(
            RabbitListenerEndpointRegistry registry,
            SimpleRabbitListenerContainerFactory inboxRabbitListenerContainerFactory,
            RabbitMqInboxProperties properties,
            InboxRabbitListener handler,
            DefaultMessageHandlerMethodFactory rabbitMessageHandlerMethodFactory) {
        return new InboxRabbitListenerRegistrar(
                registry,
                inboxRabbitListenerContainerFactory,
                properties,
                handler,
                rabbitMessageHandlerMethodFactory);
    }

    // ── Топология (design.md D6): декларируется консьюмером, RabbitAdmin
    //    создаёт объекты в брокере при старте ─────────────────────────────

    @Bean
    public TopicExchange inboxEventsExchange(RabbitMqInboxProperties properties) {
        return new TopicExchange(properties.exchange(), true, false);
    }

    @Bean
    public Queue inboxQueue(RabbitMqInboxProperties properties) {
        return QueueBuilder.durable(properties.queue())
                .withArgument("x-dead-letter-exchange", properties.deadLetterExchange())
                .withArgument("x-single-active-consumer", true)
                .build();
    }

    @Bean
    public TopicExchange txboxDeadLetterExchange(RabbitMqInboxProperties properties) {
        return new TopicExchange(properties.deadLetterExchange(), true, false);
    }

    @Bean
    public Queue inboxDeadLetterQueue(RabbitMqInboxProperties properties) {
        return QueueBuilder.durable(properties.queue() + ".dlq").build();
    }

    @Bean
    public Binding inboxBinding(Queue inboxQueue, TopicExchange inboxEventsExchange,
                                RabbitMqInboxProperties properties) {
        // имя очереди = routing key
        return BindingBuilder.bind(inboxQueue).to(inboxEventsExchange).with(properties.queue());
    }

    @Bean
    public Binding inboxDeadLetterBinding(Queue inboxDeadLetterQueue,
                                          TopicExchange txboxDeadLetterExchange,
                                          RabbitMqInboxProperties properties) {
        return BindingBuilder.bind(inboxDeadLetterQueue)
                .to(txboxDeadLetterExchange).with(properties.queue());
    }

    /**
     * Адаптер под контракт диспетчера: из {@link InboxConfiguration} он использует
     * только {@code domainEventBasePackages()}, Kafka-секция RabbitMQ-консьюмеру
     * не нужна.
     */
    private static InboxConfiguration inboxConfiguration(RabbitMqInboxProperties properties) {
        return new InboxConfiguration() {
            @Override
            public InboxKafkaConfiguration kafka() {
                throw new UnsupportedOperationException(
                        "Kafka is not configured for the RabbitMQ consumer");
            }

            @Override
            public List<String> domainEventBasePackages() {
                return properties.domainEventBasePackages();
            }
        };
    }
}
