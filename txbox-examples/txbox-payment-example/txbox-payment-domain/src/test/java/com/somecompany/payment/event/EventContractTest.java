package com.somecompany.payment.event;

import io.txbox.core.event.DomainEvent;
import io.txbox.core.event.DomainEventScanner;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.json.JsonMapper;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Контрактные тесты событий: реестр {@link DomainEventScanner}, уникальность явных
 * {@code eventType} и JSON round-trip через Jackson 3 (так payload читает inbox).
 */
class EventContractTest {

    private static final JsonMapper MAPPER = JsonMapper.builder().build();
    private static final UUID PAYMENT_ID = UUID.randomUUID();
    private static final String PROVIDER_PAYMENT_ID = "pp-9f2c1a";
    private static final BigDecimal AMOUNT = new BigDecimal("1250.50");
    private static final Instant NOW = Instant.parse("2026-01-01T09:00:00Z");

    @Test
    void scannerFindsAllFourEventsUnderExpectedKeys() {
        var registry = new DomainEventScanner(
                List.of("com.somecompany.payment.event"),
                getClass().getClassLoader()).scan();

        assertThat(registry).hasSize(4)
                .containsEntry("payment.execution-requested", PaymentEvents.ExecutionRequested.class)
                .containsEntry("provider.payment-accepted", ProviderPaymentEvents.PaymentAccepted.class)
                .containsEntry("provider.payment-succeeded", ProviderPaymentEvents.PaymentSucceeded.class)
                .containsEntry("provider.payment-rejected", ProviderPaymentEvents.PaymentRejected.class);
    }

    @Test
    void everyEventDeclaresExplicitDottedEventType() {
        var registry = new DomainEventScanner(
                List.of("com.somecompany.payment.event"),
                getClass().getClassLoader()).scan();

        assertThat(registry).allSatisfy((eventType, type) -> {
            var annotation = type.getAnnotation(DomainEvent.class);
            assertThat(annotation).isNotNull();
            assertThat(annotation.eventType()).isEqualTo(eventType).contains(".");
        });
    }

    @Test
    void executionRequestedSurvivesJsonRoundTrip() throws Exception {
        var event = new PaymentEvents.ExecutionRequested(PAYMENT_ID, AMOUNT, "RUB", NOW);

        var restored = MAPPER.readValue(
                MAPPER.writeValueAsString(event), PaymentEvents.ExecutionRequested.class);

        assertThat(restored).isEqualTo(event);
        assertThat(restored.paymentId()).isEqualTo(PAYMENT_ID);
        assertThat(restored.amount()).isEqualByComparingTo("1250.50");
        assertThat(restored.occurredAt()).isEqualTo(NOW);
    }

    @Test
    void providerEventsSurviveJsonRoundTrip() throws Exception {
        var accepted = new ProviderPaymentEvents.PaymentAccepted(
                PAYMENT_ID, PROVIDER_PAYMENT_ID, AMOUNT, "RUB", NOW);
        var succeeded = new ProviderPaymentEvents.PaymentSucceeded(
                PAYMENT_ID, PROVIDER_PAYMENT_ID, AMOUNT, "RUB", NOW);
        var rejected = new ProviderPaymentEvents.PaymentRejected(
                PAYMENT_ID, PROVIDER_PAYMENT_ID, AMOUNT, "RUB", "insufficient provider limit", NOW);

        assertThat(MAPPER.readValue(MAPPER.writeValueAsString(accepted),
                ProviderPaymentEvents.PaymentAccepted.class)).isEqualTo(accepted);
        assertThat(MAPPER.readValue(MAPPER.writeValueAsString(succeeded),
                ProviderPaymentEvents.PaymentSucceeded.class)).isEqualTo(succeeded);

        var restoredRejected = MAPPER.readValue(MAPPER.writeValueAsString(rejected),
                ProviderPaymentEvents.PaymentRejected.class);
        assertThat(restoredRejected).isEqualTo(rejected);
        assertThat(restoredRejected.paymentId()).isEqualTo(PAYMENT_ID);
        assertThat(restoredRejected.providerPaymentId()).isEqualTo(PROVIDER_PAYMENT_ID);
        assertThat(restoredRejected.amount()).isEqualByComparingTo(AMOUNT);
        assertThat(restoredRejected.reason()).isEqualTo("insufficient provider limit");
    }

    @Test
    void aggregateTypesAreStableHeaderValues() {
        assertThat(PaymentEvents.AGGREGATE_TYPE).isEqualTo("Payment");
        assertThat(ProviderPaymentEvents.AGGREGATE_TYPE).isEqualTo("ProviderPayment");
    }
}
