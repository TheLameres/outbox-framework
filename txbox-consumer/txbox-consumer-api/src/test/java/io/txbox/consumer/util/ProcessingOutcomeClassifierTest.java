package io.txbox.consumer.util;

import io.txbox.consumer.outcome.ProcessingOutcome;
import org.junit.jupiter.api.Test;
import org.springframework.dao.CannotAcquireLockException;

import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

class ProcessingOutcomeClassifierTest {

    @Test
    void deadlock_returnsRetryable() {
        var messageId = UUID.randomUUID();
        var deadlock = new CannotAcquireLockException("deadlock detected");

        var outcome = ProcessingOutcomeClassifier.classify(messageId, deadlock);

        assertThat(outcome).isInstanceOf(ProcessingOutcome.Retryable.class);
        var retryable = (ProcessingOutcome.Retryable) outcome;
        assertThat(retryable.messageId()).isEqualTo(messageId);
        assertThat(retryable.cause()).isSameAs(deadlock);
    }
}
