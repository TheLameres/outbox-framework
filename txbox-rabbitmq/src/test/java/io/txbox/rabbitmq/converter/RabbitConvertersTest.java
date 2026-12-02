package io.txbox.rabbitmq.converter;

import io.txbox.core.header.TxBoxHeaders;
import io.txbox.core.model.InboxMessage;
import io.txbox.core.model.MessagePosition;
import io.txbox.core.model.OutboxMessage;
import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Раундтрип заголовков OutboxMessage → AMQP Message → InboxMessage:
 * обе стороны используют один wire-контракт {@link TxBoxHeaders}.
 */
class RabbitConvertersTest {

    private static OutboxMessage outboxMessage() {
        return new OutboxMessage(UUID.randomUUID(), "Order", "order-1", "OrderCreated",
                "{\"id\":1}", null, Instant.now(), 2);
    }

    @Test
    void toAmqpMessage_carriesAllTxBoxHeaders_andMessageIdProperty() {
        var outbox = outboxMessage().withHeader("custom-key", "custom-value");

        var amqp = OutboxMessageRabbitConverter.toAmqpMessage(outbox);
        var props = amqp.getMessageProperties();

        assertThat(new String(amqp.getBody(), StandardCharsets.UTF_8)).isEqualTo(outbox.payload());
        assertThat(props.getMessageId()).isEqualTo(outbox.messageId().toString());
        // (Object)-каст: getHeader возвращает generic <T> T — без каста
        // компилятор не выбирает между assertThat(IntPredicate) и assertThat(Predicate)
        assertThat((Object) props.getHeader(TxBoxHeaders.MESSAGE_ID)).isEqualTo(outbox.messageId().toString());
        assertThat((Object) props.getHeader(TxBoxHeaders.EVENT_TYPE)).isEqualTo("OrderCreated");
        assertThat((Object) props.getHeader(TxBoxHeaders.AGGREGATE_TYPE)).isEqualTo("Order");
        assertThat((Object) props.getHeader(TxBoxHeaders.AGGREGATE_ID)).isEqualTo("order-1");
        assertThat((Object) props.getHeader(TxBoxHeaders.ATTEMPT)).isEqualTo("2");
        assertThat((Object) props.getHeader(TxBoxHeaders.OCCURRED_AT)).isEqualTo(outbox.timestamp().toString());
        assertThat((Object) props.getHeader("custom-key")).isEqualTo("custom-value");
    }

    @Test
    void roundTrip_preservesMessageIdAndMetadata() {
        var outbox = outboxMessage();

        var inbox = InboxMessageRabbitConverter
                .toInboxMessage(OutboxMessageRabbitConverter.toAmqpMessage(outbox));

        assertThat(inbox).hasValueSatisfying(message -> {
            assertThat(message.messageId()).isEqualTo(outbox.messageId());
            assertThat(message.eventType()).isEqualTo("OrderCreated");
            assertThat(message.source()).isEqualTo("Order");
            assertThat(message.sourceId()).isEqualTo("order-1");
            assertThat(message.payload()).isEqualTo(outbox.payload());
            assertThat(message.timestamp()).isEqualTo(outbox.timestamp());
            assertThat(message.position()).isInstanceOf(MessagePosition.RabbitMq.class);
        });
    }

    @Test
    void messageId_fromTxBoxHeader_wins() {
        var id = UUID.randomUUID();
        var amqp = messageWith(id.toString(), null);

        assertThat(InboxMessageRabbitConverter.toInboxMessage(amqp))
                .hasValueSatisfying(message -> assertThat(message.messageId()).isEqualTo(id));
    }

    @Test
    void messageId_fallsBackToAmqpMessageIdProperty() {
        var id = UUID.randomUUID();
        var amqp = messageWith(null, id.toString());

        assertThat(InboxMessageRabbitConverter.toInboxMessage(amqp))
                .hasValueSatisfying(message -> assertThat(message.messageId()).isEqualTo(id));
    }

    @Test
    void nonUuidIdentifier_isConvertedDeterministically() {
        var amqp = messageWith("not-a-uuid", null);

        var first = InboxMessageRabbitConverter.toInboxMessage(amqp);
        var second = InboxMessageRabbitConverter.toInboxMessage(amqp);

        assertThat(first).isPresent();
        assertThat(first.map(InboxMessage::messageId))
                .isEqualTo(second.map(InboxMessage::messageId));
    }

    @Test
    void messageWithoutAnyIdentifier_isFatalMarker_empty() {
        var amqp = messageWith(null, null);

        assertThat(InboxMessageRabbitConverter.toInboxMessage(amqp)).isEmpty();
    }

    private static org.springframework.amqp.core.Message messageWith(String headerId, String amqpId) {
        var props = new org.springframework.amqp.core.MessageProperties();
        if (headerId != null) {
            props.setHeader(TxBoxHeaders.MESSAGE_ID, headerId);
        }
        if (amqpId != null) {
            props.setMessageId(amqpId);
        }
        props.setHeader(TxBoxHeaders.EVENT_TYPE, "Ping");
        return new org.springframework.amqp.core.Message("{}".getBytes(StandardCharsets.UTF_8), props);
    }
}
