package io.txbox.producer.starter.config;

import io.txbox.core.model.OutboxMessage;
import io.txbox.core.routing.DestinationResolver;
import io.txbox.producer.api.OutboxPublisher;
import io.txbox.producer.kafka.KafkaOutboxPublisher;
import org.junit.jupiter.api.Test;
import org.springframework.boot.autoconfigure.AutoConfigurations;
import org.springframework.boot.autoconfigure.context.ConfigurationPropertiesAutoConfiguration;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.context.annotation.Configuration;
import org.springframework.kafka.core.KafkaTemplate;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;

class KafkaOutboxAutoConfigurationTest {

    private final ApplicationContextRunner runner = new ApplicationContextRunner()
            .withConfiguration(AutoConfigurations.of(
                    ConfigurationPropertiesAutoConfiguration.class,
                    KafkaOutboxAutoConfiguration.class))
            .withUserConfiguration(CorePropertiesConfiguration.class)
            .withBean(KafkaTemplate.class, () -> mock(KafkaTemplate.class));

    @Test
    void bindsDefaultsAndRegistersNamedKafkaBeans() {
        runner.run(context -> {
            var properties = context.getBean(KafkaOutboxProperties.class);
            assertThat(properties.routing()).isEqualTo(KafkaOutboxProperties.Routing.SUFFIX);
            assertThat(properties.topicSuffix()).isEqualTo("-events");
            assertThat(properties.fixedTopic()).isEqualTo("domain.events");
            assertThat(properties.topicByEventType()).isEmpty();
            assertThat(context).hasBean("outboxDestinationResolver");
            assertThat(context).hasBean("kafkaOutboxPublisher");
            assertThat(context).hasSingleBean(KafkaOutboxPublisher.class);
            assertThat(context.getBean(DestinationResolver.class))
                    .isEqualTo(new DestinationResolver.BySuffix("-events"));
        });
    }

    @Test
    void bindsFixedRoutingProperties() {
        runner.withPropertyValues(
                        "txbox.producer.kafka.routing=FIXED",
                        "txbox.producer.kafka.fixed-topic=orders.events")
                .run(context -> {
                    var resolver = context.getBean(DestinationResolver.class);
                    assertThat(resolver).isEqualTo(new DestinationResolver.Fixed("orders.events"));
                    assertThat(resolver.resolve(message())).isEqualTo("orders.events");
                });
    }

    @Test
    void bindsEventTypeRoutingProperties() {
        runner.withPropertyValues(
                        "txbox.producer.kafka.routing=BY_EVENT_TYPE",
                        "txbox.producer.kafka.fixed-topic=fallback.events",
                        "txbox.producer.kafka.topic-by-event-type.OrderCreated=orders.events")
                .run(context -> {
                    var resolver = context.getBean(DestinationResolver.class);
                    assertThat(resolver.resolve(message())).isEqualTo("orders.events");
                    assertThat(resolver.resolve(OutboxMessage.of("Order", "1", "Unknown", "{}")))
                            .isEqualTo("fallback.events");
                });
    }

    @Test
    void customPublisherBacksOffKafkaPublisher() {
        runner.withBean(OutboxPublisher.class, () -> mock(OutboxPublisher.class))
                .run(context -> {
                    assertThat(context).hasSingleBean(OutboxPublisher.class);
                    assertThat(context).doesNotHaveBean(KafkaOutboxPublisher.class);
                    assertThat(context).doesNotHaveBean("kafkaOutboxPublisher");
                });
    }

    private static OutboxMessage message() {
        return OutboxMessage.of("Order", "1", "OrderCreated", "{}");
    }

    @Configuration(proxyBeanMethods = false)
    @EnableConfigurationProperties(OutboxProperties.class)
    static class CorePropertiesConfiguration {
    }
}
