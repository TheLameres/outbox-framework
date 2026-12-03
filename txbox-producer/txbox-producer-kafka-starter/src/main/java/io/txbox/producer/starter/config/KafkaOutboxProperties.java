package io.txbox.producer.starter.config;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

import java.util.Map;

@ConfigurationProperties("txbox.producer.kafka")
public record KafkaOutboxProperties(
        @DefaultValue("SUFFIX") Routing routing,
        @DefaultValue("-events") String topicSuffix,
        @DefaultValue("domain.events") String fixedTopic,
        @DefaultValue Map<String, String> topicByEventType
) {
    public enum Routing {SUFFIX, FIXED, BY_EVENT_TYPE}
}
