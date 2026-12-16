package io.txbox.payment.service;

import io.txbox.core.model.OutboxMessage;
import io.txbox.kafka.converter.OutboxMessageKafkaConverter;
import com.somecompany.payment.contract.ProviderPaymentApi;
import com.somecompany.payment.contract.ProviderStatus;
import com.somecompany.payment.contract.ProviderStatementResponse;
import com.somecompany.payment.domain.PaymentStatus;
import com.somecompany.payment.event.ProviderPaymentEvents;
import io.txbox.payment.api.CreatePaymentRequest;
import io.txbox.payment.api.PaymentResponse;
import io.txbox.payment.api.ReconciliationStatus;
import io.txbox.payment.service.repository.AccountRepository;
import io.txbox.payment.service.repository.LedgerTransactionRepository;
import io.txbox.payment.service.service.PaymentService;
import io.txbox.payment.service.service.ReconciliationService;
import io.txbox.payment.api.CreatePaymentRequest;
import io.txbox.payment.api.ReconciliationRunResponse;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import tools.jackson.databind.ObjectMapper;

import java.math.BigDecimal;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;
import static org.mockito.Mockito.when;

@SpringBootTest(
        classes = PaymentServiceApplication.class,
        properties = {
                "spring.kafka.consumer.auto-offset-reset=earliest",
                "txbox.consumer.kafka.group-id=payment-reconciliation-test-${random.uuid}",
                "txbox.consumer.kafka.poll-timeout-ms=1000",
                "payment.reconciliation.grace-period=5m"
        })
@Import(TestContainersConfiguration.class)
class ReconciliationIntegrationTest {

    private static final String TOPIC = "payment.events";

    @Autowired
    PaymentService paymentService;
    @Autowired
    ReconciliationService reconciliationService;
    @Autowired
    AccountRepository accountRepository;
    @Autowired
    LedgerTransactionRepository ledgerRepository;
    @Autowired
    JdbcTemplate jdbcTemplate;
    @Autowired
    KafkaTemplate<String, String> kafkaTemplate;
    @Autowired
    ObjectMapper objectMapper;

    @MockitoBean
    ProviderPaymentApi providerApi;

    @Test
    void missingExternal_keepsReserveWithoutAutoReject_recentPaymentIgnored() {
        var payment = paymentService.create("rec-missing", new CreatePaymentRequest(
                "demo-client", "acc-client-1", new BigDecimal("50.00"), "RUB", "INV-M"));
        jdbcTemplate.update("UPDATE payment SET created_at = now() - interval '1 hour' WHERE id = ?",
                payment.id());
        paymentService.create("rec-recent", new CreatePaymentRequest(
                "demo-client", "acc-client-1", new BigDecimal("25.00"), "RUB", "INV-R"));
        var reservedBefore = accountRepository.findById("acc-client-1").orElseThrow().getReservedBalance();

        var statementId = UUID.randomUUID();
        when(providerApi.currentStatement()).thenReturn(
                new ProviderStatementResponse(statementId, Instant.now(), List.of()));

        var result = reconciliationService.run();
        var repeated = reconciliationService.run();

        assertThat(result.breaks())
                .singleElement()
                .satisfies(b -> {
                    assertThat(b.type()).isEqualTo(ReconciliationStatus.MISSING_EXTERNAL);
                    assertThat(b.paymentId()).isEqualTo(payment.id());
                });
        assertThat(repeated.lines()).isEmpty();
        assertThat(paymentService.get(payment.id()).status()).isEqualTo(PaymentStatus.RESERVED);
        assertThat(accountRepository.findById("acc-client-1").orElseThrow().getReservedBalance())
                .isEqualByComparingTo(reservedBefore);
    }

    @Test
    void lostSucceeded_recoversThroughStandardSettlementOnce() throws Exception {
        var payment = paymentService.create("rec-lost", new CreatePaymentRequest(
                "demo-client", "acc-client-1", new BigDecimal("300.00"), "RUB", "INV-L"));
        var providerPaymentId = UUID.randomUUID();
        sendProviderEvent(payment.id(), "provider.payment-accepted",
                new ProviderPaymentEvents.PaymentAccepted(payment.id(), providerPaymentId.toString(),
                        new BigDecimal("300.00"), "RUB", Instant.now()));
        await().atMost(Duration.ofSeconds(20)).untilAsserted(() ->
                assertThat(paymentService.get(payment.id()).status()).isEqualTo(PaymentStatus.PROCESSING));

        // Ответ succeeded "потерян" в Kafka, но провайдер отражает его в выписке.
        when(providerApi.currentStatement()).thenReturn(
                new ProviderStatementResponse(UUID.randomUUID(), Instant.now(), List.of(
                        new ProviderStatementResponse.Line(payment.id(), providerPaymentId,
                                new BigDecimal("300.00"), "RUB", ProviderStatus.SUCCEEDED, Instant.now()))));

        var result = reconciliationService.run();
        reconciliationService.run();

        assertThat(result.lines())
                .singleElement()
                .extracting(ReconciliationRunResponse.Line::classification)
                .isEqualTo(ReconciliationStatus.MATCHED);
        assertThat(result.breaks()).isEmpty();
        assertThat(paymentService.get(payment.id()).status()).isEqualTo(PaymentStatus.COMPLETED);
        assertThat(ledgerRepository.findAll().stream()
                .filter(t -> t.getPaymentId().equals(payment.id())))
                .singleElement();
        assertThat(accountRepository.findById("acc-client-1").orElseThrow().getPostedBalance())
                .isEqualByComparingTo("9700.00");
    }

    @Test
    void missingInternal_createsBreakWithoutLedgerEntries() {
        var unknownPaymentId = UUID.randomUUID();
        when(providerApi.currentStatement()).thenReturn(
                new ProviderStatementResponse(UUID.randomUUID(), Instant.now(), List.of(
                        new ProviderStatementResponse.Line(unknownPaymentId, UUID.randomUUID(),
                                new BigDecimal("999.00"), "RUB", ProviderStatus.SUCCEEDED, Instant.now()))));

        var result = reconciliationService.run();

        assertThat(result.breaks())
                .singleElement()
                .extracting(b -> b.type())
                .isEqualTo(ReconciliationStatus.MISSING_INTERNAL);
        assertThat(ledgerRepository.findByPaymentId(unknownPaymentId)).isEmpty();
    }

    @Test
    void amountMismatch_createsBreakWithoutMoneyChange() {
        var payment = paymentService.create("rec-amount", new CreatePaymentRequest(
                "demo-client", "acc-client-1", new BigDecimal("40.00"), "RUB", "INV-AM"));
        var reservedBefore = accountRepository.findById("acc-client-1").orElseThrow().getReservedBalance();
        when(providerApi.currentStatement()).thenReturn(
                new ProviderStatementResponse(UUID.randomUUID(), Instant.now(), List.of(
                        new ProviderStatementResponse.Line(payment.id(), UUID.randomUUID(),
                                new BigDecimal("45.00"), "RUB", ProviderStatus.SUCCEEDED, Instant.now()))));

        var result = reconciliationService.run();

        assertThat(result.breaks())
                .singleElement()
                .satisfies(b -> {
                    assertThat(b.type()).isEqualTo(ReconciliationStatus.AMOUNT_MISMATCH);
                    assertThat(b.paymentId()).isEqualTo(payment.id());
                });
        assertThat(paymentService.get(payment.id()).status()).isEqualTo(PaymentStatus.RESERVED);
        assertThat(accountRepository.findById("acc-client-1").orElseThrow().getReservedBalance())
                .isEqualByComparingTo(reservedBefore);
        assertThat(ledgerRepository.findByPaymentId(payment.id())).isEmpty();
    }

    @Test
    void statusMismatch_rejectedVsSucceededKeepsMoneyUntouched() throws Exception {
        var payment = paymentService.create("rec-status", new CreatePaymentRequest(
                "demo-client", "acc-client-1", new BigDecimal("60.00"), "RUB", "INV-SM"));
        sendProviderEvent(payment.id(), "provider.payment-rejected",
                new ProviderPaymentEvents.PaymentRejected(payment.id(), UUID.randomUUID().toString(),
                        new BigDecimal("60.00"), "RUB", "issuer declined", Instant.now()));
        await().atMost(Duration.ofSeconds(20)).untilAsserted(() ->
                assertThat(paymentService.get(payment.id()).status()).isEqualTo(PaymentStatus.REJECTED));
        var accountAfterReject = accountRepository.findById("acc-client-1").orElseThrow();

        // Выписка заявляет SUCCEEDED для внутреннего REJECTED: восстановление запрещено.
        when(providerApi.currentStatement()).thenReturn(
                new ProviderStatementResponse(UUID.randomUUID(), Instant.now(), List.of(
                        new ProviderStatementResponse.Line(payment.id(), UUID.randomUUID(),
                                new BigDecimal("60.00"), "RUB", ProviderStatus.SUCCEEDED, Instant.now()))));

        var result = reconciliationService.run();

        assertThat(result.breaks())
                .singleElement()
                .satisfies(b -> {
                    assertThat(b.type()).isEqualTo(ReconciliationStatus.STATUS_MISMATCH);
                    assertThat(b.paymentId()).isEqualTo(payment.id());
                });
        assertThat(paymentService.get(payment.id()).status()).isEqualTo(PaymentStatus.REJECTED);
        var accountAfterRun = accountRepository.findById("acc-client-1").orElseThrow();
        assertThat(accountAfterRun.getPostedBalance()).isEqualByComparingTo(accountAfterReject.getPostedBalance());
        assertThat(accountAfterRun.getReservedBalance()).isEqualByComparingTo(accountAfterReject.getReservedBalance());
        assertThat(ledgerRepository.findByPaymentId(payment.id())).isEmpty();
    }

    @Test
    void duplicateStatementLines_createBreakWithoutRecovery() {
        var payment = paymentService.create("rec-dup", new CreatePaymentRequest(
                "demo-client", "acc-client-1", new BigDecimal("70.00"), "RUB", "INV-D"));
        var reservedBefore = accountRepository.findById("acc-client-1").orElseThrow().getReservedBalance();
        when(providerApi.currentStatement()).thenReturn(
                new ProviderStatementResponse(UUID.randomUUID(), Instant.now(), List.of(
                        new ProviderStatementResponse.Line(payment.id(), UUID.randomUUID(),
                                new BigDecimal("70.00"), "RUB", ProviderStatus.ACCEPTED, Instant.now()),
                        new ProviderStatementResponse.Line(payment.id(), UUID.randomUUID(),
                                new BigDecimal("70.00"), "RUB", ProviderStatus.ACCEPTED, Instant.now()))));

        var result = reconciliationService.run();

        assertThat(result.breaks())
                .filteredOn(b -> b.paymentId().equals(payment.id()))
                .hasSize(2)
                .allSatisfy(b -> {
                    assertThat(b.type()).isEqualTo(ReconciliationStatus.DUPLICATE);
                    assertThat(b.paymentId()).isEqualTo(payment.id());
                });
        assertThat(paymentService.get(payment.id()).status()).isEqualTo(PaymentStatus.RESERVED);
        assertThat(accountRepository.findById("acc-client-1").orElseThrow().getReservedBalance())
                .isEqualByComparingTo(reservedBefore);
        assertThat(ledgerRepository.findByPaymentId(payment.id())).isEmpty();
    }

    private void sendProviderEvent(UUID paymentId, String eventType, Object event) throws Exception {
        var message = new OutboxMessage(
                UUID.randomUUID(), ProviderPaymentEvents.AGGREGATE_TYPE, paymentId.toString(),
                eventType, objectMapper.writeValueAsString(event), null, Instant.now(), 0);
        kafkaTemplate.send(OutboxMessageKafkaConverter.toProducerRecord(message, TOPIC))
                .get(10, TimeUnit.SECONDS);
    }
}
