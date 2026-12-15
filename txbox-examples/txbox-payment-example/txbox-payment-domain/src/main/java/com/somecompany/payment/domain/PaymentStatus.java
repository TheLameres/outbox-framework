package com.somecompany.payment.domain;

import java.util.Set;

/**
 * Жизненный цикл внешнего платежа (design D2).
 *
 * <pre>
 * CREATED ──▶ RESERVED ──▶ PROCESSING ──▶ COMPLETED
 *    │           │    └──────────────────▶ COMPLETED
 *    │           └───────────────────────▶ REJECTED
 *    └───────────────────────────────────▶ REJECTED
 * </pre>
 *
 * <p>Финальное событие провайдера может прийти раньше accepted и сократить путь
 * до {@code RESERVED → COMPLETED/REJECTED}. {@code COMPLETED} и {@code REJECTED}
 * терминальны; повтор итогового события и поздний accepted обрабатываются сервисом
 * как no-op и не являются переходами статуса.
 */
public enum PaymentStatus {

    CREATED,
    RESERVED,
    PROCESSING,
    COMPLETED,
    REJECTED;

    private static final Set<PaymentStatus> TERMINAL = Set.of(COMPLETED, REJECTED);

    public Set<PaymentStatus> allowedTransitions() {
        return switch (this) {
            case CREATED -> Set.of(RESERVED, REJECTED);
            case RESERVED -> Set.of(PROCESSING, COMPLETED, REJECTED);
            case PROCESSING -> Set.of(COMPLETED, REJECTED);
            case COMPLETED, REJECTED -> Set.of();
        };
    }

    public boolean canTransitionTo(PaymentStatus target) {
        return allowedTransitions().contains(target);
    }

    public boolean isTerminal() {
        return TERMINAL.contains(this);
    }
}
