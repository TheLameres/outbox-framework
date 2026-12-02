package io.txbox.producer.rabbitmq.starter.config;

import jakarta.validation.constraints.NotBlank;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;
import org.springframework.validation.annotation.Validated;

import java.time.Duration;

/**
 * Конфигурация RabbitMQ-продюсера. Prefix: {@code txbox.producer.rabbitmq}.
 *
 * <p>Пример в application.yml:
 * <pre>
 * txbox:
 *   producer:
 *     rabbitmq:
 *       exchange: "txbox.events"
 *       routing-key: "domain.events"
 *       confirm-timeout: 10s
 * </pre>
 */
@Validated
@ConfigurationProperties("txbox.producer.rabbitmq")
public record RabbitMqOutboxProperties(
        @NotBlank(message = "RabbitMQ exchange required")
        @DefaultValue("txbox.events")
        String exchange,

        @NotBlank(message = "RabbitMQ routing key required")
        @DefaultValue("domain.events")
        String routingKey,

        @DefaultValue("10s")
        Duration confirmTimeout
) {
}
