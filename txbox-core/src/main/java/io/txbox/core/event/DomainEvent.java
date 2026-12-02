package io.txbox.core.event;

import java.lang.annotation.*;

/**
 * Маркер доменного события. Помечает классы и records, которые публикуются
 * в Apache Kafka через {@code OutboxTemplate}.
 *
 * <p>Заменяет прежний интерфейс {@code DomainEvent}: наследование от интерфейса
 * создавало жёсткую связанность и затрудняло тестирование. Теперь любой класс
 * или record становится событием одной аннотацией без ограничений на иерархию.
 *
 * <p>Задавайте явный уникальный {@code eventType}: он сохраняет стабильное
 * wire-имя при переименовании класса и исключает коллизии между пакетами.
 * Пустое значение поддерживается для legacy-событий и использует простое имя
 * класса ({@code getSimpleName()}).
 *
 * <pre>{@code
 * @DomainEvent(eventType = "OrderCreated")
 * public record OrderCreated(UUID id, BigDecimal sum, Instant occurredAt) {}
 *
 * @DomainEvent(eventType = "order.created.v2")
 * public record OrderCreatedV2(UUID id, BigDecimal sum, String currency, Instant occurredAt) {}
 * }</pre>
 */
@Target(ElementType.TYPE)
@Retention(RetentionPolicy.RUNTIME)
@Documented
public @interface DomainEvent {

    /**
     * Явное уникальное имя типа события для заголовка {@code txbox-event-type}.
     * Пустая строка — legacy-fallback на {@code getClass().getSimpleName()}.
     */
    String eventType() default "";
}
