package io.txbox.rabbitmq.converter;

import io.txbox.core.header.TxBoxHeaders;
import io.txbox.core.model.InboxMessage;
import io.txbox.core.model.MessagePosition;
import org.springframework.amqp.core.Message;

import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.Optional;
import java.util.SequencedMap;
import java.util.UUID;

/**
 * Конвертер AMQP Message → InboxMessage с позицией {@link MessagePosition.RabbitMq}.
 *
 * <p>messageId: из заголовка {@code txbox-message-id}, иначе из штатного
 * AMQP-свойства messageId, иначе — {@link Optional#empty()} (признак фатального
 * сообщения: без идентификатора дедупликация невозможна, listener обязан
 * отправить его в DLQ, а не в бесконечный retry).
 *
 * <p>Нестроковый идентификатор (не UUID) детерминированно преобразуется через
 * {@code UUID.nameUUIDFromBytes} — как fallback Kafka-пути из "partition:offset".
 */
public final class InboxMessageRabbitConverter {

    private InboxMessageRabbitConverter() {
    }

    public static Optional<InboxMessage> toInboxMessage(Message amqpMessage) {
        var properties = amqpMessage.getMessageProperties();
        var headers = extractHeaders(amqpMessage);

        var messageId = resolveMessageId(headers.get(TxBoxHeaders.MESSAGE_ID))
                .or(() -> resolveMessageId(properties.getMessageId()));
        if (messageId.isEmpty()) {
            return Optional.empty();
        }

        var eventType = headers.getOrDefault(TxBoxHeaders.EVENT_TYPE, "Unknown");
        var source = headers.getOrDefault(TxBoxHeaders.AGGREGATE_TYPE, "rabbitmq");
        var sourceId = headers.getOrDefault(TxBoxHeaders.AGGREGATE_ID, "");

        var occurredAt = Optional.ofNullable(headers.get(TxBoxHeaders.OCCURRED_AT))
                .flatMap(InboxMessageRabbitConverter::parseInstant)
                .orElseGet(Instant::now);

        return Optional.of(new InboxMessage(
                messageId.get(),
                source,
                sourceId,
                eventType,
                new String(amqpMessage.getBody(), StandardCharsets.UTF_8),
                headers,
                occurredAt,
                Instant.now(),
                new MessagePosition.RabbitMq()));
    }

    private static Optional<UUID> resolveMessageId(String value) {
        if (value == null || value.isBlank()) {
            return Optional.empty();
        }
        try {
            return Optional.of(UUID.fromString(value));
        } catch (IllegalArgumentException e) {
            return Optional.of(UUID.nameUUIDFromBytes(value.getBytes(StandardCharsets.UTF_8)));
        }
    }

    private static Optional<Instant> parseInstant(String value) {
        try {
            return Optional.of(Instant.parse(value));
        } catch (Exception e) {
            return Optional.empty();
        }
    }

    private static SequencedMap<String, String> extractHeaders(Message amqpMessage) {
        var result = new LinkedHashMap<String, String>();
        amqpMessage.getMessageProperties().getHeaders()
                .forEach((key, value) -> result.put(key, String.valueOf(value)));
        return result;
    }
}
