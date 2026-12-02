package io.txbox.consumer.kafka.configuration;

import io.txbox.consumer.configuration.InboxConfiguration;

public interface KafkaInboxConfiguration extends InboxConfiguration {
    KafkaConsumerConfiguration kafka();
}
