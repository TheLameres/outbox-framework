package io.txbox.producer.rabbitmq;

import io.txbox.core.model.OutboxMessage;
import io.txbox.core.routing.DestinationResolver;
import io.txbox.producer.api.PublishOutcome;
import org.junit.jupiter.api.Test;
import org.springframework.amqp.AmqpConnectException;
import org.springframework.amqp.core.Message;
import org.springframework.amqp.core.MessageProperties;
import org.springframework.amqp.core.ReturnedMessage;
import org.springframework.amqp.support.converter.MessageConversionException;
import org.springframework.amqp.rabbit.connection.CorrelationData;
import org.springframework.amqp.rabbit.core.RabbitTemplate;

import java.time.Duration;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verifyNoInteractions;

class RabbitMqOutboxPublisherTest {

    RabbitTemplate rabbitTemplate = mock(RabbitTemplate.class);
    RabbitMqOutboxPublisher publisher = new RabbitMqOutboxPublisher(
            rabbitTemplate,
            new DestinationResolver.Fixed("domain.events"),
            "txbox.events",
            Duration.ofMillis(100));

    private static OutboxMessage message() {
        return OutboxMessage.of("Order", "1", "OrderCreated", "{}");
    }

    /** Завершает confirm-future так, как это делает брокер: ack или nack. */
    private void brokerConfirms(boolean ack) {
        doAnswer(invocation -> {
            CorrelationData correlationData = invocation.getArgument(3);
            correlationData.getFuture().complete(
                    new CorrelationData.Confirm(ack, ack ? null : "broker nack"));
            return null;
        }).when(rabbitTemplate).convertAndSend(
                anyString(), anyString(), any(Object.class), any(CorrelationData.class));
    }

    @Test
    void brokerAck_returnsPublished() {
        brokerConfirms(true);

        var outcome = publisher.publish(message());

        assertThat(outcome).isInstanceOf(PublishOutcome.Published.class);
        var published = (PublishOutcome.Published) outcome;
        assertThat(published.destination()).isEqualTo("txbox.events/domain.events");
    }

    @Test
    void brokerNack_returnsRetryable() {
        brokerConfirms(false);

        var outcome = publisher.publish(message());

        assertThat(outcome).isInstanceOf(PublishOutcome.Retryable.class);
    }

    @Test
    void confirmTimeout_returnsRetryable() {
        // future не завершается — подтверждение не пришло за confirmTimeout
        var outcome = publisher.publish(message());

        assertThat(outcome).isInstanceOf(PublishOutcome.Retryable.class);
        assertThat(((PublishOutcome.Retryable) outcome).reason()).contains("timeout");
    }

    @Test
    void brokerAckButMessageReturned_returnsRetryable() {
        // mandatory: ни одна очередь не привязана к routing key — брокер ack'ает,
        // но возвращает сообщение; return приходит до confirm (CorrelationData.getReturned)
        doAnswer(invocation -> {
            CorrelationData correlationData = invocation.getArgument(3);
            correlationData.setReturned(new ReturnedMessage(
                    new Message(new byte[0], new MessageProperties()),
                    312, "NO_ROUTE", "txbox.events", "domain.events"));
            correlationData.getFuture().complete(new CorrelationData.Confirm(true, null));
            return null;
        }).when(rabbitTemplate).convertAndSend(
                anyString(), anyString(), any(Object.class), any(CorrelationData.class));

        var outcome = publisher.publish(message());

        assertThat(outcome).isInstanceOf(PublishOutcome.Retryable.class);
        assertThat(((PublishOutcome.Retryable) outcome).reason())
                .contains("no queue bound for routing key domain.events");
    }

    @Test
    void resolverFailure_returnsFatal() {
        var destinationResolver = new DestinationResolver.Chain(List.of());
        var message = message();
        var failingPublisher = new RabbitMqOutboxPublisher(
                rabbitTemplate, destinationResolver, "txbox.events", Duration.ofMillis(100));

        var outcome = failingPublisher.publish(message);

        assertThat(outcome).isInstanceOf(PublishOutcome.Fatal.class);
        verifyNoInteractions(rabbitTemplate);
    }

    @Test
    void conversionError_returnsFatal() {
        doThrow(new MessageConversionException("cannot convert"))
                .when(rabbitTemplate).convertAndSend(
                        anyString(), anyString(), any(Object.class), any(CorrelationData.class));

        var outcome = publisher.publish(message());

        assertThat(outcome).isInstanceOf(PublishOutcome.Fatal.class);
    }

    @Test
    void brokerUnavailable_returnsRetryable() {
        doThrow(new AmqpConnectException(new java.net.ConnectException("connection refused")))
                .when(rabbitTemplate).convertAndSend(
                        anyString(), anyString(), any(Object.class), any(CorrelationData.class));

        var outcome = publisher.publish(message());

        assertThat(outcome).isInstanceOf(PublishOutcome.Retryable.class);
    }
}
