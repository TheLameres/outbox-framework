package io.txbox.producer.rabbitmq;

import io.txbox.core.model.OutboxMessage;
import io.txbox.core.routing.DestinationResolver;
import io.txbox.producer.api.OutboxPublisher;
import io.txbox.producer.api.PublishOutcome;
import io.txbox.rabbitmq.converter.OutboxMessageRabbitConverter;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.amqp.AmqpConnectException;
import org.springframework.amqp.AmqpException;
import org.springframework.amqp.AmqpIOException;
import org.springframework.amqp.AmqpTimeoutException;
import org.springframework.amqp.support.converter.MessageConversionException;
import org.springframework.amqp.rabbit.connection.CorrelationData;
import org.springframework.amqp.rabbit.core.RabbitTemplate;

import java.time.Duration;
import java.util.UUID;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;

/**
 * RabbitMQ-реализация OutboxPublisher с publisher confirms.
 *
 * <p>Публикация в topic-exchange, routing key — результат существующего
 * {@link DestinationResolver} (Kafka-модель «топик» отображается на AMQP
 * без нового конфиг-API). Успех возвращается только после подтверждения
 * брокера (ack через {@link CorrelationData}); nack/таймаут — Retryable,
 * ошибки сериализации/маршрутизации — Fatal. Зеркалит классификацию
 * {@code KafkaOutboxPublisher}.
 *
 * <p>Метод не бросает исключений — все исходы инкапсулированы в
 * {@link PublishOutcome}.
 */
@Slf4j
@RequiredArgsConstructor
public class RabbitMqOutboxPublisher implements OutboxPublisher {

    private final RabbitTemplate rabbitTemplate;
    private final DestinationResolver destinationResolver;
    private final String exchange;
    private final Duration confirmTimeout;

    private static PublishOutcome classifyAmqpError(UUID messageId, Throwable cause) {
        return switch (cause) {
            case MessageConversionException m ->
                    new PublishOutcome.Fatal(messageId, "message conversion failed: " + m.getMessage(), m);
            case AmqpConnectException a ->
                    new PublishOutcome.Retryable(messageId, "broker unavailable: " + a.getMessage(), a);
            case AmqpIOException a ->
                    new PublishOutcome.Retryable(messageId, "broker io error: " + a.getMessage(), a);
            case AmqpTimeoutException a ->
                    new PublishOutcome.Retryable(messageId, "broker timeout: " + a.getMessage(), a);
            case AmqpException a ->
                    new PublishOutcome.Retryable(messageId, a.getMessage(), a);
            default -> new PublishOutcome.Retryable(messageId, cause.getMessage(), cause);
        };
    }

    @Override
    public PublishOutcome publish(OutboxMessage message) {
        var routingKey = destinationResolver.resolve(message);
        var amqpMessage = OutboxMessageRabbitConverter.toAmqpMessage(message);
        var correlationData = new CorrelationData(message.messageId().toString());
        long startNs = System.nanoTime();

        try {
            rabbitTemplate.convertAndSend(exchange, routingKey, amqpMessage, correlationData);

            var confirm = correlationData.getFuture()
                    .get(confirmTimeout.toMillis(), TimeUnit.MILLISECONDS);
            // shortcut: deprecated Confirm API (isAck/getReason) marked for removal
            // в spring-amqp 4.1.1, перейти на новый API при апгрейде spring-amqp
            if (confirm.isAck()) {
                // mandatory: return приходит ДО confirm — getReturned() уже заполнен.
                // Сообщение вернулось = ни одна очередь не привязана к routing key;
                // Retryable, а не Fatal: типовой сценарий — продюсер задеплоен раньше
                // консьюмера, поллер повторит, пока топология не появится.
                var returned = correlationData.getReturned();
                if (returned != null) {
                    return new PublishOutcome.Retryable(message.messageId(),
                            "no queue bound for routing key " + returned.getRoutingKey(), null);
                }
                return new PublishOutcome.Published(
                        message.messageId(), exchange + "/" + routingKey,
                        Duration.ofNanos(System.nanoTime() - startNs));
            }
            return new PublishOutcome.Retryable(
                    message.messageId(), "broker nack: " + confirm.getReason(), null);

        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return new PublishOutcome.Retryable(message.messageId(), "interrupted", e);

        } catch (ExecutionException e) {
            Throwable cause = e.getCause() != null ? e.getCause() : e;
            return classifyAmqpError(message.messageId(), cause);

        } catch (TimeoutException e) {
            return new PublishOutcome.Retryable(message.messageId(), "confirm timeout", e);

        } catch (AmqpException e) {
            return classifyAmqpError(message.messageId(), e);
        }
    }
}
