package io.txbox.consumer.starter.config;

import io.txbox.consumer.kafka.configuration.KafkaConsumerConfiguration;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Positive;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;
import org.springframework.validation.annotation.Validated;

@ConfigurationProperties(prefix = "txbox.consumer.kafka")
@Validated
public record KafkaInboxProperties(
        @NotBlank(message = "Kafka topic required")
        @DefaultValue("domain.events")
        String topic,

        @NotBlank(message = "Kafka group-id required")
        @DefaultValue("inbox-consumer")
        String groupId,

        @Positive(message = "Concurrency must be > 0")
        @DefaultValue("1")
        int concurrency,

        @Positive(message = "Poll timeout must be > 0")
        @DefaultValue("3000")
        long pollTimeoutMs
) implements KafkaConsumerConfiguration {
}
