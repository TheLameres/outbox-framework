package io.txbox.consumer.rabbitmq.starter.config;

import jakarta.validation.Valid;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;
import org.springframework.validation.annotation.Validated;

import java.time.Duration;
import java.util.List;

/**
 * Конфигурация RabbitMQ-консьюмера (inbox). Prefix: {@code txbox.consumer.rabbitmq}.
 *
 * <p>Пример в application.yml:
 * <pre>
 * txbox:
 *   consumer:
 *     rabbitmq:
 *       queue: "domain.events"
 *       exchange: "txbox.events"
 *       dead-letter-exchange: "txbox.dlx"
 *       retry:
 *         max-attempts: 5
 *         initial-interval: 1s
 *         multiplier: 2.0
 *         max-interval: 30s
 * </pre>
 */
@Validated
@ConfigurationProperties("txbox.consumer.rabbitmq")
public record RabbitMqInboxProperties(
        @NotBlank(message = "RabbitMQ queue required")
        @DefaultValue("domain.events")
        String queue,

        @NotBlank(message = "RabbitMQ exchange required")
        @DefaultValue("txbox.events")
        String exchange,

        @NotBlank(message = "RabbitMQ dead-letter exchange required")
        @DefaultValue("txbox.dlx")
        String deadLetterExchange,

        @Valid @DefaultValue Retry retry,

        @DefaultValue List<String> domainEventBasePackages
) {

    public RabbitMqInboxProperties {
        if (domainEventBasePackages == null) {
            domainEventBasePackages = List.of();
        }
    }

    public record Retry(
            @Min(value = 1, message = "max-attempts must be >= 1")
            @DefaultValue("5")
            int maxAttempts,

            @DefaultValue("1s")
            Duration initialInterval,

            @DefaultValue("2.0")
            double multiplier,

            @DefaultValue("30s")
            Duration maxInterval
    ) {
    }
}
