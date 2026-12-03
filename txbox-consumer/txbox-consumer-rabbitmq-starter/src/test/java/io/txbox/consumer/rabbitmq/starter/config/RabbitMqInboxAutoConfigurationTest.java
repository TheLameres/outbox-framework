package io.txbox.consumer.rabbitmq.starter.config;

import io.txbox.consumer.dispatcher.InboxEventDispatcher;
import io.txbox.consumer.jpa.repository.InboxJpaRepository;
import io.txbox.consumer.rabbitmq.listener.InboxRabbitListener;
import io.txbox.consumer.rabbitmq.starter.registrar.InboxRabbitListenerRegistrar;
import io.txbox.consumer.starter.config.InboxAutoConfiguration;
import io.txbox.consumer.starter.config.InboxEntityAutoConfiguration;
import io.txbox.consumer.starter.health.InboxHealthIndicator;
import io.txbox.consumer.starter.metrics.InboxMetrics;
import io.txbox.consumer.store.InboxStore;
import jakarta.persistence.EntityManagerFactory;
import org.junit.jupiter.api.Test;
import org.springframework.amqp.AmqpRejectAndDontRequeueException;
import org.springframework.amqp.core.Binding;
import org.springframework.amqp.core.Message;
import org.springframework.amqp.core.MessageProperties;
import org.springframework.amqp.core.Queue;
import org.springframework.amqp.core.TopicExchange;
import org.springframework.amqp.rabbit.config.StatelessRetryOperationsInterceptor;
import org.springframework.amqp.rabbit.config.SimpleRabbitListenerContainerFactory;
import org.springframework.amqp.rabbit.connection.ConnectionFactory;
import org.springframework.amqp.rabbit.listener.RabbitListenerEndpointRegistry;
import org.springframework.amqp.listener.ListenerExecutionFailedException;
import org.springframework.beans.factory.config.BeanFactoryPostProcessor;
import org.springframework.boot.autoconfigure.AutoConfigurations;
import org.springframework.boot.autoconfigure.context.ConfigurationPropertiesAutoConfiguration;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.util.ClassUtils;
import tools.jackson.databind.ObjectMapper;

import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.RETURNS_DEEP_STUBS;
import static org.mockito.Mockito.mock;

class RabbitMqInboxAutoConfigurationTest {

    ApplicationContextRunner runner = new ApplicationContextRunner()
            .withConfiguration(AutoConfigurations.of(
                    ConfigurationPropertiesAutoConfiguration.class,
                    InboxEntityAutoConfiguration.class,
                    InboxAutoConfiguration.class,
                    RabbitMqInboxAutoConfiguration.class))
            // После repository scanning, но до создания настоящего repository.
            .withBean(BeanFactoryPostProcessor.class, () -> beanFactory ->
                    beanFactory.registerSingleton("inboxJpaRepository", mock(InboxJpaRepository.class)))
            .withBean(EntityManagerFactory.class,
                    () -> mock(EntityManagerFactory.class, RETURNS_DEEP_STUBS))
            .withBean(ConnectionFactory.class, () -> mock(ConnectionFactory.class))
            // в реальном приложении создаётся Boot RabbitAnnotationDrivenConfiguration
            .withBean(RabbitListenerEndpointRegistry.class, () -> mock(RabbitListenerEndpointRegistry.class))
            .withBean(ObjectMapper.class, () -> mock(ObjectMapper.class));

    @Test
    void registersListenerStoreAndRegistrar() {
        runner.run(context -> {
            assertThat(context).hasSingleBean(InboxStore.class);
            assertThat(context).hasSingleBean(InboxEventDispatcher.class);
            assertThat(context).hasSingleBean(InboxHealthIndicator.class);
            assertThat(context).hasSingleBean(InboxMetrics.class);
            assertThat(context).hasSingleBean(InboxRabbitListener.class);
            assertThat(context).hasSingleBean(InboxRabbitListenerRegistrar.class);
            assertThat(context).hasSingleBean(SimpleRabbitListenerContainerFactory.class);
            assertThat(context).hasBean("inboxRabbitListenerContainerFactory");
            assertThat(context).hasBean("inboxRabbitListenerRegistrar");
            assertThat(ClassUtils.isPresent(
                    "org.springframework.kafka.core.ConsumerFactory", context.getClassLoader())).isFalse();
        });
    }

    @Test
    void declaresTopology() {
        runner.run(context -> {
            var queue = context.getBean("inboxQueue", Queue.class);
            assertThat(queue.getName()).isEqualTo("domain.events");
            assertThat(queue.getArguments())
                    .containsEntry("x-dead-letter-exchange", "txbox.dlx")
                    .containsEntry("x-single-active-consumer", true);

            assertThat(context.getBean("inboxEventsExchange", TopicExchange.class).getName())
                    .isEqualTo("txbox.events");
            assertThat(context.getBean("txboxDeadLetterExchange", TopicExchange.class).getName())
                    .isEqualTo("txbox.dlx");
            assertThat(context.getBean("inboxDeadLetterQueue", Queue.class).getName())
                    .isEqualTo("domain.events.dlq");

            var bindings = context.getBeansOfType(Binding.class).values();
            assertThat(bindings).hasSize(2);
            assertThat(bindings).allSatisfy(binding ->
                    assertThat(binding.getRoutingKey()).isEqualTo("domain.events"));
        });
    }

    @Test
    void containerRejectsWithoutRequeue() {
        // Дефолт spring-rabbit — requeue: без false исчерпавшее retry сообщение
        // зациклилось бы в основной очереди вместо DLQ.
        runner.run(context -> {
            var factory = context.getBean(SimpleRabbitListenerContainerFactory.class);
            assertThat(ReflectionTestUtils.getField(factory, "defaultRequeueRejected"))
                    .isEqualTo(false);
        });
    }

    @Test
    void bindsRetryProperties_andExhaustedRetryPropagates() {
        runner.withPropertyValues(
                        "txbox.consumer.rabbitmq.retry.max-attempts=3",
                        "txbox.consumer.rabbitmq.retry.initial-interval=1ms",
                        "txbox.consumer.rabbitmq.retry.max-interval=5ms")
                .run(context -> {
                    var interceptor = retryInterceptor(context.getBean(SimpleRabbitListenerContainerFactory.class));

                    var calls = new AtomicInteger();
                    var failure = new RuntimeException("db down");

                    // RejectAndDontRequeueRecoverer бросает ListenerExecutionFailedException
                    // с cause-цепочкой: AmqpRejectAndDontRequeueException → исходный failure
                    assertThatThrownBy(() -> interceptor.invoke(invocation(calls, failure)))
                            .isInstanceOf(ListenerExecutionFailedException.class)
                            .hasCauseInstanceOf(AmqpRejectAndDontRequeueException.class)
                            .hasRootCause(failure);
                    assertThat(calls.get())
                            .as("stateless retry: ровно max-attempts вызовов, затем reject без requeue")
                            .isEqualTo(3);
                });
    }

    @Test
    void fatalRejectionIsNotRetried() {
        runner.withPropertyValues(
                        "txbox.consumer.rabbitmq.retry.max-attempts=3",
                        "txbox.consumer.rabbitmq.retry.initial-interval=1ms",
                        "txbox.consumer.rabbitmq.retry.max-interval=5ms")
                .run(context -> {
                    var interceptor = retryInterceptor(context.getBean(SimpleRabbitListenerContainerFactory.class));

                    var calls = new AtomicInteger();
                    var fatal = new AmqpRejectAndDontRequeueException("fatal");

                    assertThatThrownBy(() -> interceptor.invoke(invocation(calls, fatal)))
                            .isInstanceOf(ListenerExecutionFailedException.class)
                            .hasCauseInstanceOf(AmqpRejectAndDontRequeueException.class);
                    assertThat(calls.get())
                            .as("Fatal обходит retry-интерцептор — сразу reject без requeue")
                            .isEqualTo(1);
                });
    }

    private static StatelessRetryOperationsInterceptor retryInterceptor(SimpleRabbitListenerContainerFactory factory) {
        var adviceChain = (Object[]) ReflectionTestUtils.getField(factory, "adviceChain");
        assertThat(adviceChain).isNotEmpty();
        return (StatelessRetryOperationsInterceptor) adviceChain[0];
    }

    private static org.aopalliance.intercept.MethodInvocation invocation(
            AtomicInteger calls, RuntimeException toThrow) {
        try {
            var method = InboxRabbitListener.class.getMethod("listen", Message.class);
            return new org.aopalliance.intercept.MethodInvocation() {
                @Override
                public java.lang.reflect.Method getMethod() {
                    return method;
                }

                @Override
                public Object[] getArguments() {
                    // recoverer берёт AMQP Message из args[1] — без него AIOOBE до recover'а
                    return new Object[]{null, new Message(new byte[0], new MessageProperties())};
                }

                @Override
                public Object proceed() {
                    calls.incrementAndGet();
                    throw toThrow;
                }

                @Override
                public Object getThis() {
                    return null;
                }

                @Override
                public java.lang.reflect.AccessibleObject getStaticPart() {
                    return method;
                }
            };
        } catch (NoSuchMethodException e) {
            throw new IllegalStateException(e);
        }
    }
}
