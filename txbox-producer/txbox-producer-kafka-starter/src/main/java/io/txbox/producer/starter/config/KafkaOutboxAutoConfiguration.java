package io.txbox.producer.starter.config;

import io.txbox.core.routing.DestinationResolver;
import io.txbox.producer.api.OutboxPublisher;
import io.txbox.producer.kafka.KafkaOutboxPublisher;
import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.boot.autoconfigure.condition.ConditionalOnClass;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.kafka.core.KafkaTemplate;

@AutoConfiguration(after = OutboxAutoConfiguration.class)
@ConditionalOnClass(KafkaTemplate.class)
@EnableConfigurationProperties(KafkaOutboxProperties.class)
public class KafkaOutboxAutoConfiguration {

    @Bean
    @ConditionalOnMissingBean(DestinationResolver.class)
    DestinationResolver outboxDestinationResolver(KafkaOutboxProperties properties) {
        return switch (properties.routing()) {
            case SUFFIX -> new DestinationResolver.BySuffix(properties.topicSuffix());
            case FIXED -> new DestinationResolver.Fixed(properties.fixedTopic());
            case BY_EVENT_TYPE -> new DestinationResolver.ByEventType(
                    properties.topicByEventType(), properties.fixedTopic());
        };
    }

    @Bean
    @ConditionalOnMissingBean(OutboxPublisher.class)
    KafkaOutboxPublisher kafkaOutboxPublisher(KafkaTemplate<String, String> kafkaTemplate,
                                              DestinationResolver resolver,
                                              OutboxProperties properties) {
        return new KafkaOutboxPublisher(
                kafkaTemplate,
                resolver,
                properties.retry().sendTimeout());
    }
}
