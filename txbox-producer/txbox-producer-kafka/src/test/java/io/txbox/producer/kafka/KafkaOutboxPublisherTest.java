package io.txbox.producer.kafka;

import io.txbox.core.model.OutboxMessage;
import io.txbox.core.routing.DestinationResolver;
import io.txbox.producer.api.PublishOutcome;
import org.apache.kafka.clients.producer.ProducerRecord;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentMatchers;
import org.springframework.kafka.core.KafkaTemplate;

import java.time.Duration;
import java.util.List;
import java.util.concurrent.CompletableFuture;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

class KafkaOutboxPublisherTest {

    private final KafkaTemplate<String, String> kafkaTemplate = mock();

    @Test
    void resolverFailure_returnsFatal() {
        var destinationResolver = new DestinationResolver.Chain(List.of());
        var message = message();
        var publisher = new KafkaOutboxPublisher(kafkaTemplate, destinationResolver, Duration.ofMillis(100));

        var outcome = publisher.publish(message);

        assertThat(outcome).isInstanceOf(PublishOutcome.Fatal.class);
        verifyNoInteractions(kafkaTemplate);
    }

    @Test
    void brokerRetriableFailure_returnsRetryable() {
        when(kafkaTemplate.send(ArgumentMatchers.<ProducerRecord<String, String>>any())).thenReturn(CompletableFuture.failedFuture(
                new org.apache.kafka.common.errors.TimeoutException("broker timeout")));
        var publisher = publisher();

        var outcome = publisher.publish(message());

        assertThat(outcome).isInstanceOf(PublishOutcome.Retryable.class);
    }

    @Test
    void sendTimeout_returnsRetryable() {
        when(kafkaTemplate.send(ArgumentMatchers.<ProducerRecord<String, String>>any())).thenReturn(new CompletableFuture<>());
        var publisher = publisher();

        var outcome = publisher.publish(message());

        assertThat(outcome).isInstanceOf(PublishOutcome.Retryable.class);
        assertThat(((PublishOutcome.Retryable) outcome).reason()).contains("timeout");
    }

    private KafkaOutboxPublisher publisher() {
        return new KafkaOutboxPublisher(
                kafkaTemplate, new DestinationResolver.Fixed("domain.events"), Duration.ofMillis(10));
    }

    private static OutboxMessage message() {
        return OutboxMessage.of("Order", "1", "OrderCreated", "{}");
    }
}
