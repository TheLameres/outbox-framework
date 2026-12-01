package io.txbox.consumer.annotation;

import java.lang.annotation.*;

/**
 * Маркер метода-обработчика входящего события.
 * Параметры:
 * <ul>
 *   <li>Десериализованное событие (DomainEvent или POJO) — маршируется по типу</li>
 *   <li>{@link io.txbox.consumer.model.InboundEventContext} (опционально) — метаданные</li>
 * </ul>
 *
 * <p>Метод НЕ должен быть помечен {@code @Transactional}: транзакцию открывает
 * {@code InboxKafkaListener}, и handler исполняется внутри неё — обработка
 * идёт в одной TX, где также сохраняется статус в inbox-таблице.
 * {@code @Transactional} на методе handler'а создал бы вторую транзакционную
 * границу и лишнюю проксификацию, нарушая семантику «обработка + inbox-отметка
 * в одной транзакции».
 *
 * <p>Порядок вызова среди handler'ов одного eventType задаётся
 * {@code @org.springframework.core.annotation.Order} на методе handler'а.
 * Метод без {@code @Order} получает {@code Ordered.LOWEST_PRECEDENCE}
 * (выполняется последним).
 *
 * <p>Исключение → {@link io.txbox.consumer.outcome.ProcessingOutcome.Retryable}
 * (если не маркирована как {@code Fatal} через {@code fromThrowable}).
 *
 * <p>Допускает мета-использование: может применяться на других
 * {@code @interface}-декларациях для создания составных аннотаций.
 */
@Target({ElementType.METHOD, ElementType.ANNOTATION_TYPE})
@Retention(RetentionPolicy.RUNTIME)
@Documented
public @interface InboxEventHandler {

    /**
     * Тип события. Сопоставляется с txbox-event-type header.
     * Wildcard {@code "*"} — принимает любой eventType.
     */
    String eventType();

    /**
     * Пропускать handler, если событие с тем же {@code messageId} уже завершено в inbox
     * (PROCESSED / FAILED / SKIPPED) и пришло повторно под другим (partition, offset).
     * Проверка выполняется через {@code InboxStore.wasProcessed(messageId)}.
     *
     * <p>Дубликат по тому же (partition, offset) отсекается раньше, на уровне listener,
     * независимо от этого флага. {@code false} — handler выполнится и для дубликата
     * (нужно, если побочный эффект сам идемпотентен или должен повторяться).
     */
    boolean idempotent() default true;
}
