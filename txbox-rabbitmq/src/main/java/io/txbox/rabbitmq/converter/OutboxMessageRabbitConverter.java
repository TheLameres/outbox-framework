package io.txbox.rabbitmq.converter;

import io.txbox.core.header.TxBoxHeaders;
import io.txbox.core.model.OutboxMessage;
import org.springframework.amqp.core.Message;
import org.springframework.amqp.core.MessageProperties;

import java.nio.charset.StandardCharsets;

/**
 * Конвертер OutboxMessage → AMQP Message для RabbitMQ.
 * Переносит все txbox-заголовки в AMQP headers — тот же wire-контракт,
 * что и у Kafka-конвертера. messageId дублируется в штатное свойство
 * {@code MessageProperties.messageId}.
 */
public final class OutboxMessageRabbitConverter {

    private OutboxMessageRabbitConverter() {
    }

    public static Message toAmqpMessage(OutboxMessage message) {
        var properties = new MessageProperties();
        properties.setMessageId(message.messageId().toString());

        addHeader(properties, TxBoxHeaders.MESSAGE_ID, message.messageId().toString());
        addHeader(properties, TxBoxHeaders.EVENT_TYPE, message.eventType());
        addHeader(properties, TxBoxHeaders.AGGREGATE_TYPE, message.aggregateType());
        addHeader(properties, TxBoxHeaders.AGGREGATE_ID, message.aggregateId());
        addHeader(properties, TxBoxHeaders.ATTEMPT, Integer.toString(message.attempt()));
        addHeader(properties, TxBoxHeaders.OCCURRED_AT, message.timestamp().toString());

        // Пользовательские заголовки (custom routing, priority, etc.)
        message.headers().forEach((key, value) -> addHeader(properties, key, value));

        return new Message(message.payload().getBytes(StandardCharsets.UTF_8), properties);
    }

    private static void addHeader(MessageProperties properties, String key, String value) {
        if (value != null) {
            properties.setHeader(key, value);
        }
    }
}
