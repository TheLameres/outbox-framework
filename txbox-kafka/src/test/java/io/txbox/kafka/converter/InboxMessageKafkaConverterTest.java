package io.txbox.kafka.converter;

import io.txbox.core.header.TxBoxHeaders;
import io.txbox.core.model.MessagePosition;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.apache.kafka.common.header.internals.RecordHeaders;
import org.apache.kafka.common.record.TimestampType;
import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

class InboxMessageKafkaConverterTest {

    private static final int PARTITION = 2;
    private static final long OFFSET = 42L;
    private static final Instant RECEIVED_AT = Instant.parse("2025-01-02T03:04:05Z");

    @Test
    void validHeaders_preserveMetadataAndUseRecordTimestampAsReceivedAt() {
        var messageId = UUID.randomUUID();
        var occurredAt = Instant.parse("2025-01-02T01:02:03Z");
        var record = record("order-1");
        addHeader(record, TxBoxHeaders.MESSAGE_ID, messageId.toString());
        addHeader(record, TxBoxHeaders.EVENT_TYPE, "OrderCreated");
        addHeader(record, TxBoxHeaders.AGGREGATE_TYPE, "Order");
        addHeader(record, TxBoxHeaders.OCCURRED_AT, occurredAt.toString());

        var message = InboxMessageKafkaConverter.convert(record);

        assertThat(message.messageId()).isEqualTo(messageId);
        assertThat(message.source()).isEqualTo("Order");
        assertThat(message.sourceId()).isEqualTo("order-1");
        assertThat(message.eventType()).isEqualTo("OrderCreated");
        assertThat(message.payload()).isEqualTo(record.value());
        assertThat(message.timestamp()).isEqualTo(occurredAt);
        assertThat(message.receivedAt()).isEqualTo(RECEIVED_AT);
        assertThat(message.position()).isEqualTo(new MessagePosition.Kafka(PARTITION, OFFSET));
    }

    @Test
    void missingHeaders_useDeterministicIdTopicEmptySourceIdAndOccurredAtFallback() {
        var record = record(null);
        var before = Instant.now();

        var message = InboxMessageKafkaConverter.convert(record);

        var after = Instant.now();
        assertThat(message.messageId()).isEqualTo(expectedFallbackId());
        assertThat(message.source()).isEqualTo("orders");
        assertThat(message.sourceId()).isEmpty();
        assertThat(message.eventType()).isEqualTo("Unknown");
        assertThat(message.timestamp()).isBetween(before, after);
        assertThat(message.receivedAt()).isEqualTo(RECEIVED_AT);
    }

    @Test
    void malformedMessageIdAndOccurredAt_useListenerFallbacks() {
        var record = record("order-1");
        addHeader(record, TxBoxHeaders.MESSAGE_ID, "not-a-uuid");
        addHeader(record, TxBoxHeaders.OCCURRED_AT, "not-an-instant");
        var before = Instant.now();

        var message = InboxMessageKafkaConverter.convert(record);

        var after = Instant.now();
        assertThat(message.messageId()).isEqualTo(expectedFallbackId());
        assertThat(message.timestamp()).isBetween(before, after);
    }

    private static ConsumerRecord<String, String> record(String key) {
        return new ConsumerRecord<>(
                "orders", PARTITION, OFFSET,
                RECEIVED_AT.toEpochMilli(), TimestampType.CREATE_TIME,
                -1, -1, key, "{\"id\":1}", new RecordHeaders(), Optional.empty());
    }

    private static void addHeader(ConsumerRecord<String, String> record, String key, String value) {
        record.headers().add(key, value.getBytes(StandardCharsets.UTF_8));
    }

    private static UUID expectedFallbackId() {
        return UUID.nameUUIDFromBytes((PARTITION + ":" + OFFSET).getBytes(StandardCharsets.UTF_8));
    }
}
