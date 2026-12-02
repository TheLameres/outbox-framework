package io.txbox.consumer.kafka.configuration;

public interface KafkaConsumerConfiguration {
    String topic();
    String groupId();
    int concurrency();
    long pollTimeoutMs();

}
