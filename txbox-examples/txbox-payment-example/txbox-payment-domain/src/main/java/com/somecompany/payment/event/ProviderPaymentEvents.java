package com.somecompany.payment.event;

import io.txbox.core.event.DomainEvent;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

/**
 * События provider-simulator.
 *
 * <p>Ключ Kafka — {@code paymentId} (не {@code providerPaymentId}), чтобы все события
 * одного платежа попадали в одну партицию независимо от {@code txbox-aggregate-type}.
 */
public sealed interface ProviderPaymentEvents {

    String AGGREGATE_TYPE = "ProviderPayment";

    /**
     * Провайдер принял команду в обработку; payment-service переводит платёж в {@code PROCESSING}.
     */
    @DomainEvent(eventType = "provider.payment-accepted")
    record PaymentAccepted(UUID paymentId,
                           String providerPaymentId,
                           BigDecimal amount,
                           String currency,
                           Instant occurredAt) implements ProviderPaymentEvents {
    }

    /**
     * Провайдер успешно исполнил платёж; payment-service списывает резерв и создаёт проводки.
     */
    @DomainEvent(eventType = "provider.payment-succeeded")
    record PaymentSucceeded(UUID paymentId,
                            String providerPaymentId,
                            BigDecimal amount,
                            String currency,
                            Instant occurredAt) implements ProviderPaymentEvents {
    }

    /**
     * Окончательный отказ провайдера; payment-service освобождает только активный резерв.
     */
    @DomainEvent(eventType = "provider.payment-rejected")
    record PaymentRejected(UUID paymentId,
                           String providerPaymentId,
                           BigDecimal amount,
                           String currency,
                           String reason,
                           Instant occurredAt) implements ProviderPaymentEvents {
    }
}
