package com.somecompany.payment.event;

import io.txbox.core.event.DomainEvent;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

/**
 * События payment-service.
 *
 * <p>Ключ Kafka — {@code paymentId}, {@code txbox-aggregate-type} = {@code Payment}.
 */
public sealed interface PaymentEvents {

    String AGGREGATE_TYPE = "Payment";

    /**
     * Средства зарезервированы; команда на исполнение внешнего платежа сохранена в outbox
     * в одной транзакции с резервом. Потребитель — provider-simulator.
     */
    @DomainEvent(eventType = "payment.execution-requested")
    record ExecutionRequested(UUID paymentId,
                              BigDecimal amount,
                              String currency,
                              Instant occurredAt) implements PaymentEvents {
    }
}
