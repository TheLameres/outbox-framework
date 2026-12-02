package io.txbox.producer.starter.polling;

import io.txbox.core.model.OutboxMessage;
import io.txbox.producer.api.OutboxPublisher;
import io.txbox.producer.api.OutboxStore;
import io.txbox.producer.api.PublishOutcome;
import io.txbox.producer.starter.config.OutboxProperties;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.time.Duration;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class OutboxPollerTest {

    private final OutboxStore store = mock(OutboxStore.class);
    private final OutboxPublisher publisher = mock(OutboxPublisher.class);

    @Test
    void close_isIdempotent() {
        try (var poller = new OutboxPoller(store, publisher, properties(true))) {
            assertThatCode(poller::close).doesNotThrowAnyException();
            assertThatCode(poller::close).doesNotThrowAnyException();
        }
    }

    @Test
    void interruptedFutureGet_restoresInterruptFlag() {
        var message = message();
        when(store.claimBatch(anyInt())).thenReturn(List.of(message));
        when(publisher.publish(message)).thenReturn(published(message));
        try (var poller = new OutboxPoller(store, publisher, properties(true))) {
            Thread.currentThread().interrupt();
            try {
                poller.poll();

                assertThat(Thread.currentThread().isInterrupted()).isTrue();
                verify(store).applyOutcomes(argThat(outcomes ->
                        outcomes.size() == 1 && outcomes.getFirst() instanceof PublishOutcome.Retryable), eq(5));
            } finally {
                assertThat(Thread.interrupted()).isTrue();
            }
        }
    }

    @ParameterizedTest
    @ValueSource(booleans = {true, false})
    void close_waitsForActivePublication(boolean virtualThreads) throws Exception {
        var message = message();
        var publishStarted = new CountDownLatch(1);
        var publishRelease = new CountDownLatch(1);
        when(store.claimBatch(anyInt())).thenReturn(List.of(message));
        when(publisher.publish(message)).thenAnswer(ignored -> {
            publishStarted.countDown();
            if (!publishRelease.await(5, TimeUnit.SECONDS)) {
                throw new IllegalStateException("publication was not released");
            }
            return published(message);
        });
        var poller = new OutboxPoller(store, publisher, properties(virtualThreads));
        var testExecutor = Executors.newFixedThreadPool(2);

        try {
            var poll = testExecutor.submit(poller::poll);
            assertThat(publishStarted.await(5, TimeUnit.SECONDS)).isTrue();
            var close = testExecutor.submit(poller::close);

            assertThatThrownBy(() -> close.get(100, TimeUnit.MILLISECONDS))
                    .isInstanceOf(TimeoutException.class);

            publishRelease.countDown();
            close.get(5, TimeUnit.SECONDS);
            poll.get(5, TimeUnit.SECONDS);
            verify(store).applyOutcomes(argThat(outcomes ->
                    outcomes.size() == 1 && outcomes.getFirst() instanceof PublishOutcome.Published), eq(5));
        } finally {
            publishRelease.countDown();
            testExecutor.shutdownNow();
            poller.close();
        }
    }

    private static OutboxProperties properties(boolean virtualThreads) {
        return new OutboxProperties(
                true,
                new OutboxProperties.Polling(
                        true, Duration.ofSeconds(1), 10, virtualThreads, 1, Duration.ofMinutes(5)),
                new OutboxProperties.Retry(5, Duration.ofSeconds(10)),
                null,
                null);
    }

    private static OutboxMessage message() {
        return OutboxMessage.of("Order", "1", "OrderCreated", "{}");
    }

    private static PublishOutcome.Published published(OutboxMessage message) {
        return new PublishOutcome.Published(message.messageId(), "domain.events", Duration.ZERO);
    }
}
