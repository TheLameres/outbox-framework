package io.txbox.producer.starter.template;

import io.txbox.core.event.DomainEvent;
import io.txbox.core.model.OutboxMessage;
import io.txbox.producer.api.OutboxStore;
import lombok.RequiredArgsConstructor;
import tools.jackson.databind.ObjectMapper;

import java.util.List;
import java.util.function.Function;

/**
 * Публичный API для бизнес-кода. Сериализует объект, помеченный {@link DomainEvent},
 * в JSON → OutboxMessage → store.save().
 *
 * <p>Принимает любой объект с аннотацией {@code @DomainEvent}: class, record,
 * sealed-иерархия — без наследования от интерфейса.
 * Норма — явный уникальный {@code @DomainEvent.eventType()}. Для legacy-событий
 * с пустым атрибутом поддерживается fallback на {@code getClass().getSimpleName()}.
 *
 * <p>Всегда вызывается внутри {@code @Transactional}-метода (TX#1).
 *
 * <pre>{@code
 * @DomainEvent(eventType = "OrderCreated")
 * public record OrderCreated(UUID id, BigDecimal sum, Instant occurredAt) {}
 *
 * @Transactional
 * public void createOrder(UUID customerId, BigDecimal total) {
 *     var order = orders.save(new Order(customerId, total));
 *     outbox.publish(
 *         new OrderCreated(order.getId(), total, Instant.now()),
 *         "Order",
 *         order.getId().toString()
 *     );
 * }
 * }</pre>
 */
@RequiredArgsConstructor
public class OutboxTemplate {

    private final OutboxStore store;
    private final ObjectMapper objectMapper;

    /**
     * Публикует одно событие. Объект должен быть помечен {@code @DomainEvent}
     * с явным eventType; для legacy-событий поддерживается fallback на getSimpleName().
     */
    public void publish(Object event, String aggregateType, String aggregateId) {
        store.save(toMessage(event, aggregateType, aggregateId));
    }

    /**
     * Batch-публикация нескольких событий в одной TX.
     * Все объекты должны быть помечены {@code @DomainEvent}.
     */
    public void publishAll(List<?> events, String aggregateType, String aggregateId) {
        store.saveAll(events.stream()
                .map(e -> toMessage(e, aggregateType, aggregateId))
                .toList());
    }

    /**
     * Полный контроль через converter — кастомные заголовки, routing.
     */
    public void publish(Object event, Function<Object, OutboxMessage> converter) {
        store.save(converter.apply(event));
    }

    // ── helpers ───────────────────────────────────────────────────────────────

    private OutboxMessage toMessage(Object event, String aggregateType, String aggregateId) {
        var eventType = resolveEventType(event);
        var payload = serialize(event);
        return OutboxMessage.of(aggregateType, aggregateId, eventType, payload);
    }

    /**
     * Определяет явный eventType из аннотации {@code @DomainEvent}.
     * Пустая строка — поддерживаемый legacy-fallback на getSimpleName().
     *
     * @throws IllegalArgumentException если класс не помечен {@code @DomainEvent}
     */
    private String resolveEventType(Object event) {
        var clazz = event.getClass();
        var annotation = clazz.getAnnotation(DomainEvent.class);
        if (annotation == null) {
            throw new IllegalArgumentException(
                    "Event class " + clazz.getName() + " is not annotated with @DomainEvent. " +
                    "Add @DomainEvent to the event class or record.");
        }
        var explicit = annotation.eventType();
        return explicit.isBlank() ? clazz.getSimpleName() : explicit;
    }

    private String serialize(Object event) {
        try {
            return objectMapper.writeValueAsString(event);
        } catch (Exception e) {
            throw new IllegalStateException("Failed to serialize event: " + event, e);
        }
    }
}
