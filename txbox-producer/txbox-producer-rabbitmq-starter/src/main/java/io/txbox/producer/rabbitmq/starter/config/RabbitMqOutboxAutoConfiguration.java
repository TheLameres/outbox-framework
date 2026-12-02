package io.txbox.producer.rabbitmq.starter.config;

import io.txbox.core.routing.DestinationResolver;
import io.txbox.producer.api.OutboxPublisher;
import io.txbox.producer.rabbitmq.RabbitMqOutboxPublisher;
import io.txbox.producer.starter.config.OutboxAutoConfiguration;
import org.springframework.amqp.rabbit.connection.CachingConnectionFactory;
import org.springframework.amqp.rabbit.core.RabbitTemplate;
import org.springframework.beans.factory.config.BeanPostProcessor;
import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.boot.autoconfigure.condition.ConditionalOnClass;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.amqp.core.TopicExchange;
import org.springframework.context.annotation.Bean;

/**
 * Автоконфигурация RabbitMQ-продюсера outbox: публикатор с publisher confirms,
 * topic-exchange {@code txbox.events}, маршрутизация через {@link DestinationResolver}.
 *
 * <p>Регистрируется ДО {@link OutboxAutoConfiguration}: его Kafka-бины
 * ({@code @ConditionalOnMissingBean(OutboxPublisher.class)}) отступают, когда
 * RabbitMQ-публикатор уже зарегистрирован.
 */
@AutoConfiguration(before = OutboxAutoConfiguration.class)
@ConditionalOnClass(RabbitTemplate.class)
@EnableConfigurationProperties(RabbitMqOutboxProperties.class)
public class RabbitMqOutboxAutoConfiguration {

    @Bean
    @ConditionalOnMissingBean(DestinationResolver.class)
    DestinationResolver rabbitMqDestinationResolver(RabbitMqOutboxProperties properties) {
        // shortcut: только фиксированный routing key (= имя очереди консьюмера);
        // другие стратегии — своим бином DestinationResolver, убирать когда
        // появится запрос на SUFFIX/BY_EVENT_TYPE-маппинг как у Kafka.
        return new DestinationResolver.Fixed(properties.routingKey());
    }

    @Bean
    @ConditionalOnMissingBean(OutboxPublisher.class)
    RabbitMqOutboxPublisher rabbitMqOutboxPublisher(RabbitTemplate rabbitTemplate,
                                                    DestinationResolver destinationResolver,
                                                    RabbitMqOutboxProperties properties) {
        // mandatory: unroutable-сообщение возвращается (ReturnedMessage в CorrelationData),
        // а не молча дропается брокером с ack — иначе outbox-запись ушла бы в PROCESSED
        rabbitTemplate.setMandatory(true);
        return new RabbitMqOutboxPublisher(
                rabbitTemplate, destinationResolver,
                properties.exchange(), properties.confirmTimeout());
    }

    @Bean
    TopicExchange txboxEventsExchange(RabbitMqOutboxProperties properties) {
        return new TopicExchange(properties.exchange(), true, false);
    }

    /**
     * Publisher confirms: без ConfirmType.CORRELATED future {@code CorrelationData}
     * не завершается, и публикатор не смог бы дождаться ack брокера (design.md D4).
     * Выставляется только если пользователь не настроил тип подтверждений сам.
     */
    @Bean
    static BeanPostProcessor rabbitMqPublisherConfirmsEnabler() {
        return new BeanPostProcessor() {
            @Override
            public Object postProcessAfterInitialization(Object bean, String beanName) {
                if (bean instanceof CachingConnectionFactory connectionFactory
                        && !connectionFactory.isPublisherConfirms()) {
                    connectionFactory.setPublisherConfirmType(
                            CachingConnectionFactory.ConfirmType.CORRELATED);
                }
                return bean;
            }
        };
    }
}
