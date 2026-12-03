package io.txbox.consumer.starter.config;

import io.txbox.consumer.dispatcher.InboxEventDispatcher;
import io.txbox.consumer.kafka.listener.InboxKafkaListener;
import io.txbox.consumer.starter.registrar.InboxKafkaListenerRegistrar;
import io.txbox.consumer.store.InboxStore;
import org.junit.jupiter.api.Test;
import org.springframework.boot.autoconfigure.AutoConfigurations;
import org.springframework.boot.autoconfigure.context.ConfigurationPropertiesAutoConfiguration;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.kafka.config.ConcurrentKafkaListenerContainerFactory;
import org.springframework.kafka.config.KafkaListenerEndpointRegistry;
import org.springframework.kafka.core.ConsumerFactory;
import org.springframework.kafka.listener.ContainerProperties;
import org.springframework.messaging.handler.annotation.support.DefaultMessageHandlerMethodFactory;
import org.springframework.test.util.ReflectionTestUtils;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;

class InboxKafkaAutoConfigurationTest {

    private final ApplicationContextRunner runner = new ApplicationContextRunner()
            .withConfiguration(AutoConfigurations.of(
                    ConfigurationPropertiesAutoConfiguration.class,
                    InboxKafkaAutoConfiguration.class))
            .withBean(InboxStore.class, () -> mock(InboxStore.class))
            .withBean(InboxEventDispatcher.class, () -> mock(InboxEventDispatcher.class))
            .withBean(ConsumerFactory.class, () -> mock(ConsumerFactory.class))
            .withBean(KafkaListenerEndpointRegistry.class, () -> mock(KafkaListenerEndpointRegistry.class));

    @Test
    void bindsDefaultsAndRegistersNamedKafkaBeans() {
        runner.run(context -> {
            var properties = context.getBean(KafkaInboxProperties.class);
            assertThat(properties.topic()).isEqualTo("domain.events");
            assertThat(properties.groupId()).isEqualTo("inbox-consumer");
            assertThat(properties.concurrency()).isEqualTo(1);
            assertThat(properties.pollTimeoutMs()).isEqualTo(3000);

            assertThat(context).hasBean("inboxListenerContainerFactory");
            assertThat(context).hasBean("inboxKafkaListenerRegistrar");
            assertThat(context).hasSingleBean(InboxKafkaListener.class);
            assertThat(context).hasSingleBean(InboxKafkaListenerRegistrar.class);
            assertThat(context).hasSingleBean(DefaultMessageHandlerMethodFactory.class);

            var factory = context.getBean("inboxListenerContainerFactory",
                    ConcurrentKafkaListenerContainerFactory.class);
            assertThat(factory.getContainerProperties().getAckMode())
                    .isEqualTo(ContainerProperties.AckMode.MANUAL);
        });
    }

    @Test
    void bindsConcurrencyAndPollTimeout() {
        runner.withPropertyValues(
                        "txbox.consumer.kafka.concurrency=3",
                        "txbox.consumer.kafka.poll-timeout-ms=1500")
                .run(context -> {
                    var factory = context.getBean(ConcurrentKafkaListenerContainerFactory.class);
                    assertThat(ReflectionTestUtils.getField(factory, "concurrency")).isEqualTo(3);
                    assertThat(factory.getContainerProperties().getPollTimeout()).isEqualTo(1500);
                });
    }

    @Test
    void rejectsBlankTopic() {
        runner.withPropertyValues("txbox.consumer.kafka.topic=")
                .run(context -> assertThat(context).hasFailed());
    }
}
