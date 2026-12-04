package io.coffeeshop.inventory.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.Instant;
import java.util.UUID;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;

/**
 * Терминальное локальное решение склада по заказу.
 *
 * <p>Не является состоянием саги: запись только запрещает позднему
 * {@code order.placed} повторно изменить остатки или опубликовать новый ответ.
 */
// shortcut: решения REJECTED/CANCELLED не очищаются по retention; добавить очистку только при выходе за пределы короткого демо.
@Entity
@Table(name = "inventory_order_decisions")
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class InventoryOrderDecisionEntity {

    public enum Decision {
        REJECTED,
        CANCELLED
    }

    @Id
    @Column(name = "order_id", nullable = false, updatable = false)
    private UUID orderId;

    @Enumerated(EnumType.STRING)
    @Column(name = "decision", nullable = false, updatable = false, length = 20)
    private Decision decision;

    @Column(name = "decided_at", nullable = false, updatable = false)
    private Instant decidedAt;

    public static InventoryOrderDecisionEntity of(UUID orderId, Decision decision) {
        var entity = new InventoryOrderDecisionEntity();
        entity.orderId = orderId;
        entity.decision = decision;
        entity.decidedAt = Instant.now();
        return entity;
    }
}
