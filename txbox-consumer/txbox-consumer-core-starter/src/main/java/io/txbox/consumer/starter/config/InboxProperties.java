package io.txbox.consumer.starter.config;

import io.txbox.consumer.configuration.InboxConfiguration;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Positive;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;
import org.springframework.validation.annotation.Validated;

import java.util.List;

/**
 * Конфигурация для consumer (inbox) обработки.
 *
 * <p>Если {@code domain-event-base-packages} не задан, сканирование выполняется
 * по пакетам, зарегистрированным аннотацией {@code @SpringBootApplication}
 * (через {@code AutoConfigurationPackages}).
 */
@ConfigurationProperties(prefix = "txbox.consumer")
@Validated
public record InboxProperties(
        @Valid @DefaultValue InboxJpaProperties jpa,
        @DefaultValue List<String> domainEventBasePackages
) implements InboxConfiguration {

    public InboxProperties {
        if (domainEventBasePackages == null) {
            domainEventBasePackages = List.of();
        }
    }

    public record InboxJpaProperties(
            @Positive(message = "Batch size must be > 0")
            @DefaultValue("10")
            int batchSize
    ) {
    }
}
