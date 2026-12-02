package io.txbox.consumer.rabbitmq.starter.integration.listeners;

import io.txbox.consumer.annotation.InboxEventHandler;
import io.txbox.consumer.annotation.InboxEventListener;
import io.txbox.consumer.model.InboundEventContext;
import io.txbox.consumer.rabbitmq.starter.integration.TestRabbitPing;
import lombok.extern.slf4j.Slf4j;

import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * Обработчик для RabbitMQ-интеграционных тестов — зеркало FlakyPingListener.
 * Вынесен в отдельный пакет: проверяется, что {@code @InboxEventListener}
 * находится сканированием компонентов.
 *
 * <p>Счётчик попыток — по {@code messageId}: тесты в одном контексте не влияют
 * друг на друга.
 */
@Slf4j
@InboxEventListener(source = TestRabbitPing.AGGREGATE_TYPE)
public class FlakyRabbitPingListener {

    private final Map<UUID, AtomicInteger> attemptsByMessage = new ConcurrentHashMap<>();

    @InboxEventHandler(eventType = TestRabbitPing.EVENT_TYPE)
    public void onPing(TestRabbitPing event, InboundEventContext context) {
        int attempt = attemptsByMessage
                .computeIfAbsent(context.messageId(), id -> new AtomicInteger())
                .incrementAndGet();

        log.info("Rabbit ping attempt {}: messageId={}, text={}",
                attempt, context.messageId(), event.text());

        if (TestRabbitPing.FAIL_FATALLY.equals(event.text())) {
            // Постоянная ошибка: классификатор отнесёт её к Fatal → DLQ без retry.
            throw new IllegalArgumentException("simulated permanent failure");
        }
        if (TestRabbitPing.FAIL_ALWAYS.equals(event.text())) {
            // Временная ошибка на каждой попытке: retry до исчерпания → DLQ.
            throw new RuntimeException("simulated permanent transient failure");
        }
        if (!TestRabbitPing.SUCCEED_IMMEDIATELY.equals(event.text()) && attempt == 1) {
            throw new RuntimeException("simulated transient failure, attempt " + attempt);
        }

        log.info("Rabbit ping processed: messageId={}, attempt={}", context.messageId(), attempt);
    }

    public int attempts(UUID messageId) {
        var counter = attemptsByMessage.get(messageId);
        return counter == null ? 0 : counter.get();
    }

    public void reset() {
        attemptsByMessage.clear();
    }
}
