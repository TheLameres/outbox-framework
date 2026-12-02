package io.txbox.consumer.rabbitmq.starter.integration;

import io.txbox.core.event.DomainEvent;

/**
 * Тестовое событие RabbitMQ-интеграционных тестов. Отдельный класс, чтобы
 * {@code DomainEventScanner} гарантированно нашёл его сканированием пакетов.
 */
@DomainEvent(eventType = TestRabbitPing.EVENT_TYPE)
public record TestRabbitPing(String text) {

    public static final String EVENT_TYPE = "test.rabbit.ping";
    public static final String AGGREGATE_TYPE = "Test";

    /** Маркер: handler не падает. */
    public static final String SUCCEED_IMMEDIATELY = "__succeed__";

    /** Маркер: постоянная ошибка (IllegalArgumentException → Fatal), повторов нет. */
    public static final String FAIL_FATALLY = "__fatal__";

    /** Маркер: временная ошибка на каждой попытке — retry до исчерпания, затем DLQ. */
    public static final String FAIL_ALWAYS = "__always_fail__";
}
