package io.txbox.consumer.starter.metrics;

import io.micrometer.core.instrument.MeterRegistry;
import io.txbox.consumer.store.InboxStore;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.scheduling.annotation.Scheduled;

/**
 * Метрики для inbox.
 * Публикует в Micrometer счётчики RECEIVED, PROCESSED, FAILED.
 * Регистрируется как бин в InboxAutoConfiguration.
 */
@Slf4j
@RequiredArgsConstructor
public class InboxMetrics {

    private final InboxStore store;
    private final MeterRegistry registry;

    @Scheduled(fixedRateString = "${txbox.consumer.metrics.publish-interval:30000}")
    public void publishMetrics() {
        try {
            var stats = store.getStats();

            registry.gauge("txbox.inbox.received", stats.received());
            registry.gauge("txbox.inbox.processed", stats.processed());
            registry.gauge("txbox.inbox.failed", stats.failed());

        } catch (Exception e) {
            log.warn("Failed to publish inbox metrics", e);
        }
    }
}
