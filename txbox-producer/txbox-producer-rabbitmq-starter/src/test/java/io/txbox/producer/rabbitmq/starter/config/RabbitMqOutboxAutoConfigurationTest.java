package io.txbox.producer.rabbitmq.starter.config;

import io.txbox.core.model.OutboxMessage;
import io.txbox.core.routing.DestinationResolver;
import io.txbox.producer.api.OutboxPublisher;
import io.txbox.producer.rabbitmq.RabbitMqOutboxPublisher;
import org.junit.jupiter.api.Test;
import org.springframework.amqp.core.TopicExchange;
import org.springframework.amqp.rabbit.connection.CachingConnectionFactory;
import org.springframework.amqp.rabbit.core.RabbitTemplate;
import org.springframework.boot.autoconfigure.AutoConfigurations;
import org.springframework.boot.autoconfigure.context.ConfigurationPropertiesAutoConfiguration;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;

class RabbitMqOutboxAutoConfigurationTest {

    ApplicationContextRunner runner = new ApplicationContextRunner()
            .withConfiguration(AutoConfigurations.of(
                    ConfigurationPropertiesAutoConfiguration.class,
                    RabbitMqOutboxAutoConfiguration.class))
            .withBean(RabbitTemplate.class, () -> mock(RabbitTemplate.class));

    @Test
    void registersPublisherExchangeAndResolver() {
        runner.run(context -> {
            assertThat(context).hasSingleBean(RabbitMqOutboxPublisher.class);
            assertThat(context).hasSingleBean(OutboxPublisher.class);
            assertThat(context).hasSingleBean(DestinationResolver.class);
            assertThat(context.getBean(TopicExchange.class).getName()).isEqualTo("txbox.events");
        });
    }

    @Test
    void bindsCustomProperties() {
        runner.withPropertyValues(
                        "txbox.producer.rabbitmq.exchange=custom.exchange",
                        "txbox.producer.rabbitmq.routing-key=custom.key",
                        "txbox.producer.rabbitmq.confirm-timeout=5s")
                .run(context -> {
                    assertThat(context.getBean(TopicExchange.class).getName())
                            .isEqualTo("custom.exchange");
                    var resolver = context.getBean(DestinationResolver.class);
                    assertThat(resolver.resolve(OutboxMessage.of("Order", "1", "OrderCreated", "{}")))
                            .isEqualTo("custom.key");
                });
    }

    @Test
    void enablesCorrelatedPublisherConfirms() {
        runner.withBean(CachingConnectionFactory.class,
                        () -> new CachingConnectionFactory(mock(com.rabbitmq.client.ConnectionFactory.class)))
                .run(context -> assertThat(context.getBean(CachingConnectionFactory.class)
                        .isPublisherConfirms()).isTrue());
    }
}
