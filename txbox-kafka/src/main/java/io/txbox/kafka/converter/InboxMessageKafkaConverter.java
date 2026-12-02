package io.txbox.kafka.converter;

import io.txbox.core.model.InboxMessage;
import io.txbox.core.model.MessagePosition;
import io.txbox.core.header.TxBoxHeaders;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.apache.kafka.common.header.Headers;

import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.SequencedMap;
import java.util.UUID;

/**
 * Конвертер ConsumerRecord → InboxMessage.
 *
 * <p>messageId: берётся из заголовка {@code txbox-message-id}; если отсутствует
 * или malformed — вычисляется детерминированно как {@code UUID.nameUUIDFromBytes("partition:offset")},
 * что гарантирует идемпотентность дедупликации даже для сообщений без заголовков.
 */
public final class InboxMessageKafkaConverter {

    private InboxMessageKafkaConverter() {
    }

    private static UUID parseUUID(String value, int partition, long offset) {
        if (value != null && !value.isBlank()) {
            try {
                return UUID.fromString(value);
            } catch (IllegalArgumentException ignored) {
            }
        }
        return UUID.nameUUIDFromBytes(
                (partition + ":" + offset).getBytes(StandardCharsets.UTF_8));
    }

    private static Instant parseInstant(String value) {
        if (value != null && !value.isBlank()) {
            try {
                return Instant.parse(value);
            } catch (Exception ignored) {
            }
        }
        return Instant.now();
    }

    public static InboxMessage convert(ConsumerRecord<String, String> record) {
        var headers = extractHeaders(record.headers());
        var messageId = parseUUID(headers.get(TxBoxHeaders.MESSAGE_ID), record.partition(), record.offset());
        var eventType = headers.getOrDefault(TxBoxHeaders.EVENT_TYPE, "Unknown");
        var occurredAt = parseInstant(headers.get(TxBoxHeaders.OCCURRED_AT));
        var source = headers.getOrDefault(TxBoxHeaders.AGGREGATE_TYPE, record.topic());
        var sourceId = record.key() != null ? record.key() : "";

        return new InboxMessage(
                messageId,
                source,
                sourceId,
                eventType,
                record.value(),
                headers,
                occurredAt,
                Instant.ofEpochMilli(record.timestamp()),
                new MessagePosition.Kafka(record.partition(), record.offset())
        );
    }

    public static SequencedMap<String, String> extractHeaders(Headers kafkaHeaders) {
        var result = new LinkedHashMap<String, String>();
        kafkaHeaders.forEach(h ->
                result.put(h.key(), new String(h.value(), StandardCharsets.UTF_8)));
        return result;
    }
}
