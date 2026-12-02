package io.txbox.consumer.starter.metrics;

import io.micrometer.core.instrument.MeterRegistry;
import io.txbox.consumer.store.InboxStore;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

@ExtendWith(OutputCaptureExtension.class)
class InboxMetricsTest {

    @Test
    void storeFailure_logsWarningWithCauseAndDoesNotThrow(CapturedOutput output) {
        var store = mock(InboxStore.class);
        var failure = new IllegalStateException("db down");
        when(store.getStats()).thenThrow(failure);
        var metrics = new InboxMetrics(store, mock(MeterRegistry.class));

        assertThatCode(metrics::publishMetrics).doesNotThrowAnyException();

        assertThat(output).contains("Failed to publish inbox metrics")
                .contains("java.lang.IllegalStateException: db down");
    }
}
