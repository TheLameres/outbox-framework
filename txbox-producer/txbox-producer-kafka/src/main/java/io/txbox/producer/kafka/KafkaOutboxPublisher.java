package io.txbox.producer.kafka;

import io.txbox.core.model.OutboxMessage;
import io.txbox.core.routing.DestinationResolver;
import io.txbox.kafka.converter.OutboxMessageKafkaConverter;
import io.txbox.producer.api.OutboxPublisher;
import io.txbox.producer.api.PublishOutcome;
import lombok.RequiredArgsConstructor;
import org.springframework.kafka.core.KafkaTemplate;

import java.time.Duration;
import java.util.UUID;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import org.apache.kafka.common.errors.RecordTooLargeException;
import org.apache.kafka.common.errors.RetriableException;
import org.apache.kafka.common.errors.SerializationException;

/**
 * Kafka-реализация OutboxPublisher.
 * Использует OutboxMessageKafkaConverter (txbox-kafka) для маппинга заголовков.
 * Блокирующий get() на виртуальном потоке не занимает платформенный поток —
 * поэтому параллельная публикация батча безопасна.
 */
@RequiredArgsConstructor
public class KafkaOutboxPublisher implements OutboxPublisher {

    private final KafkaTemplate<String, String> kafkaTemplate;
    private final DestinationResolver destinationResolver;
    private final Duration sendTimeout;

    private static PublishOutcome classifyKafkaError(UUID messageId, Throwable cause) {
        return switch (cause) {
            case RetriableException r ->
                    new PublishOutcome.Retryable(messageId, "kafka retriable: " + r.getMessage(), r);
            case RecordTooLargeException r ->
                    new PublishOutcome.Fatal(messageId, "record too large", r);
            case SerializationException r ->
                    new PublishOutcome.Fatal(messageId, "serialization failed", r);
            default -> new PublishOutcome.Retryable(messageId, cause.getMessage(), cause);
        };
    }

    @Override
    public PublishOutcome publish(OutboxMessage message) {
        try {
            var topic = destinationResolver.resolve(message);
            long startNs = System.nanoTime();
            var record = OutboxMessageKafkaConverter.toProducerRecord(message, topic);

            kafkaTemplate.send(record).get(sendTimeout.toMillis(), TimeUnit.MILLISECONDS);
            return new PublishOutcome.Published(
                    message.messageId(), topic,
                    Duration.ofNanos(System.nanoTime() - startNs));

        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return new PublishOutcome.Retryable(message.messageId(), "interrupted", e);

        } catch (ExecutionException e) {
            var cause = e.getCause() != null ? e.getCause() : e;
            return classifyKafkaError(message.messageId(), cause);

        } catch (TimeoutException e) {
            return new PublishOutcome.Retryable(message.messageId(), "send timeout", e);

        } catch (RetriableException e) {
            return classifyKafkaError(message.messageId(), e);

        } catch (RuntimeException e) {
            return new PublishOutcome.Fatal(message.messageId(), "publish preparation failed: " + e.getMessage(), e);
        }
    }
}
