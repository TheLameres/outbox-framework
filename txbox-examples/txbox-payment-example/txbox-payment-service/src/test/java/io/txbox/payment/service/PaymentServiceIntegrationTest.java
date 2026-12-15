package io.txbox.payment.service;

import io.txbox.consumer.jpa.repository.InboxJpaRepository;
import io.txbox.core.model.MessageStatus;
import io.txbox.core.model.OutboxMessage;
import io.txbox.kafka.converter.OutboxMessageKafkaConverter;
import com.somecompany.payment.domain.PaymentStatus;
import com.somecompany.payment.event.ProviderPaymentEvents;
import io.txbox.payment.service.domain.EntryDirection;
import io.txbox.payment.service.domain.PaymentEntity;
import io.txbox.payment.service.repository.AccountRepository;
import io.txbox.payment.service.repository.LedgerTransactionRepository;
import io.txbox.payment.service.repository.PaymentRepository;
import io.txbox.payment.service.service.ConflictException;
import io.txbox.payment.service.service.PaymentService;
import io.txbox.payment.service.web.dto.CreatePaymentRequest;
import io.txbox.payment.service.web.dto.PaymentResponse;
import io.txbox.producer.jpa.repository.OutboxJpaRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.kafka.core.KafkaTemplate;
import tools.jackson.databind.ObjectMapper;

import java.math.BigDecimal;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.awaitility.Awaitility.await;

/**
 * Сквозные проверки payment-service на реальных PostgreSQL 17 и Kafka:
 * идемпотентность, конкурентный резерв, двойная запись и бизнес-guards.
 */
@SpringBootTest(
        classes = PaymentServiceApplication.class,
        properties = {
                "spring.kafka.consumer.auto-offset-reset=earliest",
                "txbox.consumer.kafka.group-id=payment-service-test-${random.uuid}",
                "txbox.consumer.kafka.poll-timeout-ms=1000",
                "payment.provider.statement-url=http://localhost:1/statements/current"
        })
@Import(TestContainersConfiguration.class)
class PaymentServiceIntegrationTest {

    private static final String TOPIC = "payment.events";

    @Autowired
    PaymentService paymentService;
    @Autowired
    PaymentRepository paymentRepository;
    @Autowired
    AccountRepository accountRepository;
    @Autowired
    LedgerTransactionRepository ledgerRepository;
    @Autowired
    OutboxJpaRepository outboxRepository;
    @Autowired
    InboxJpaRepository inboxRepository;
    @Autowired
    JdbcTemplate jdbcTemplate;
    @Autowired
    KafkaTemplate<String, String> kafkaTemplate;
    @Autowired
    ObjectMapper objectMapper;

    @BeforeEach
    void resetBalances() {
        jdbcTemplate.update("UPDATE account SET posted_balance = 10000.00, reserved_balance = 0 WHERE id = 'acc-client-1'");
        jdbcTemplate.update("UPDATE account SET posted_balance = 0.00, reserved_balance = 0 WHERE id = 'PROVIDER_CLEARING'");
    }

    @Test
    @DisplayName("Параллельные одинаковые запросы дают один paymentId и один резерв; другой payload — конфликт")
    void idempotentCreate_parallelSameRequestAndConflict() throws Exception {
        var request = new CreatePaymentRequest("demo-client", "acc-client-1",
                new BigDecimal("100.00"), "RUB", "INV-1");

        List<PaymentResponse> responses;
        try (var executor = Executors.newVirtualThreadPerTaskExecutor()) {
            Callable<PaymentResponse> call = () -> paymentService.create("key-same", request);
            responses = executor.invokeAll(List.of(call, call)).stream()
                    .map(f -> {
                        try {
                            return f.get();
                        } catch (Exception e) {
                            throw new IllegalStateException(e);
                        }
                    })
                    .toList();
        }

        assertThat(responses).extracting(PaymentResponse::id).containsOnly(responses.getFirst().id());
        assertThat(responses.getFirst().status()).isEqualTo(PaymentStatus.RESERVED);
        var account = accountRepository.findById("acc-client-1").orElseThrow();
        assertThat(account.getReservedBalance()).isEqualByComparingTo("100.00");
        assertThat(outboxRepository.findAll())
                .filteredOn(e -> e.getAggregateId().equals(responses.getFirst().id().toString()))
                .hasSize(1);

        assertThatThrownBy(() -> paymentService.create("key-same",
                new CreatePaymentRequest("demo-client", "acc-client-1",
                        new BigDecimal("150.00"), "RUB", "INV-1")))
                .isInstanceOf(ConflictException.class);
        assertThat(accountRepository.findById("acc-client-1").orElseThrow().getReservedBalance())
                .isEqualByComparingTo("100.00");
    }

    @Test
    @DisplayName("Конкуренция за остаток 100 RUB: один RESERVED, другой REJECTED/INSUFFICIENT_FUNDS")
    void concurrentReserve_insufficientFundsForSecond() throws Exception {
        jdbcTemplate.update("""
                INSERT INTO account (id, account_type, currency, posted_balance, reserved_balance, created_at, updated_at)
                VALUES ('acc-tight', 'CUSTOMER', 'RUB', 100.00, 0.00, now(), now())
                """);

        try (var executor = Executors.newVirtualThreadPerTaskExecutor()) {
            Callable<PaymentResponse> first = () -> paymentService.create("key-a",
                    new CreatePaymentRequest("c1", "acc-tight", new BigDecimal("100.00"), "RUB", "INV-A"));
            Callable<PaymentResponse> second = () -> paymentService.create("key-b",
                    new CreatePaymentRequest("c2", "acc-tight", new BigDecimal("100.00"), "RUB", "INV-B"));
            var results = executor.invokeAll(List.of(first, second)).stream()
                    .map(f -> {
                        try {
                            return f.get();
                        } catch (Exception e) {
                            throw new IllegalStateException(e);
                        }
                    })
                    .toList();

            assertThat(results).extracting(PaymentResponse::status)
                    .containsExactlyInAnyOrder(PaymentStatus.RESERVED, PaymentStatus.REJECTED);
            assertThat(results.stream().filter(r -> r.status() == PaymentStatus.REJECTED).findFirst())
                    .get()
                    .extracting(PaymentResponse::rejectionReason)
                    .isEqualTo("INSUFFICIENT_FUNDS");
        }

        var account = accountRepository.findById("acc-tight").orElseThrow();
        assertThat(account.getAvailableBalance()).isEqualByComparingTo("0.00");
        assertThat(account.getPostedBalance()).isEqualByComparingTo("100.00");
    }

    @Test
    @DisplayName("Happy path: accepted → succeeded создаёт ровно одну сбалансированную проводку; повтор — no-op")
    void happyPath_singleBalancedLedgerAndDuplicateSucceeded() throws Exception {
        var payment = paymentService.create("key-happy", new CreatePaymentRequest(
                "demo-client", "acc-client-1", new BigDecimal("100.00"), "RUB", "INV-H"));
        awaitAccepted(payment.id());

        sendProviderEvent(payment.id(), "provider.payment-accepted",
                new ProviderPaymentEvents.PaymentAccepted(payment.id(), UUID.randomUUID().toString(),
                        new BigDecimal("100.00"), "RUB", Instant.now()));
        awaitStatus(payment.id(), PaymentStatus.PROCESSING);

        var succeeded = new ProviderPaymentEvents.PaymentSucceeded(
                payment.id(), UUID.randomUUID().toString(), new BigDecimal("100.00"), "RUB", Instant.now());
        sendProviderEvent(payment.id(), "provider.payment-succeeded", succeeded);
        awaitStatus(payment.id(), PaymentStatus.COMPLETED);

        // Повтор succeeded с новым messageId не создаёт вторые проводки и не меняет остатки.
        sendProviderEvent(payment.id(), "provider.payment-succeeded", succeeded);
        Thread.sleep(1_000);

        var account = accountRepository.findById("acc-client-1").orElseThrow();
        var clearing = accountRepository.findById("PROVIDER_CLEARING").orElseThrow();
        assertThat(account.getPostedBalance()).isEqualByComparingTo("9900.00");
        assertThat(account.getReservedBalance()).isEqualByComparingTo("0.00");
        assertThat(clearing.getPostedBalance()).isEqualByComparingTo("100.00");

        var transactions = ledgerRepository.findAll().stream()
                .filter(t -> t.getPaymentId().equals(payment.id()))
                .toList();
        assertThat(transactions).singleElement().satisfies(tx -> {
            assertThat(tx.getEntries()).hasSize(2);
            var debit = tx.getEntries().stream().filter(e -> e.getDirection() == EntryDirection.DEBIT)
                    .findFirst().orElseThrow().getAmount();
            var credit = tx.getEntries().stream().filter(e -> e.getDirection() == EntryDirection.CREDIT)
                    .findFirst().orElseThrow().getAmount();
            assertThat(debit).isEqualByComparingTo(credit).isEqualByComparingTo("100.00");
        });
    }

    @Test
    @DisplayName("Финал до accepted: RESERVED → COMPLETED, поздний accepted и конфликтный reject не меняют деньги")
    void finalBeforeAccepted_andConflictingLateReject() throws Exception {
        var payment = paymentService.create("key-early", new CreatePaymentRequest(
                "demo-client", "acc-client-1", new BigDecimal("200.00"), "RUB", "INV-E"));

        sendProviderEvent(payment.id(), "provider.payment-succeeded",
                new ProviderPaymentEvents.PaymentSucceeded(payment.id(), UUID.randomUUID().toString(),
                        new BigDecimal("200.00"), "RUB", Instant.now()));
        awaitStatus(payment.id(), PaymentStatus.COMPLETED);

        sendProviderEvent(payment.id(), "provider.payment-accepted",
                new ProviderPaymentEvents.PaymentAccepted(payment.id(), UUID.randomUUID().toString(),
                        new BigDecimal("200.00"), "RUB", Instant.now()));
        var conflictMessageId = sendProviderEvent(payment.id(), "provider.payment-rejected",
                new ProviderPaymentEvents.PaymentRejected(payment.id(), UUID.randomUUID().toString(),
                        new BigDecimal("200.00"), "RUB", "late opposite decision", Instant.now()));

        await().atMost(Duration.ofSeconds(15)).untilAsserted(() ->
                assertThat(inboxRepository.findById(conflictMessageId)).get()
                        .extracting(e -> e.getStatus()).isEqualTo(MessageStatus.FAILED));

        var stored = paymentService.get(payment.id());
        assertThat(stored.status()).isEqualTo(PaymentStatus.COMPLETED);
        assertThat(stored.history()).extracting(PaymentResponse.StatusChange::toStatus)
                .containsExactly(PaymentStatus.CREATED, PaymentStatus.RESERVED, PaymentStatus.COMPLETED);
        assertThat(accountRepository.findById("acc-client-1").orElseThrow().getPostedBalance())
                .isEqualByComparingTo("9800.00");
    }

    private void awaitAccepted(UUID paymentId) {
        await().atMost(Duration.ofSeconds(20)).untilAsserted(() ->
                assertThat(outboxRepository.findAll())
                        .anyMatch(e -> paymentId.toString().equals(e.getAggregateId())
                                && "payment.execution-requested".equals(e.getEventType())
                                && e.getStatus() == MessageStatus.PROCESSED));
    }

    private void awaitStatus(UUID paymentId, PaymentStatus status) {
        await().atMost(Duration.ofSeconds(20)).untilAsserted(() ->
                assertThat(paymentRepository.findById(paymentId)).get()
                        .extracting(PaymentEntity::getStatus).isEqualTo(status));
    }

    private UUID sendProviderEvent(UUID paymentId, String eventType, Object event) throws Exception {
        var messageId = UUID.randomUUID();
        var message = new OutboxMessage(
                messageId,
                ProviderPaymentEvents.AGGREGATE_TYPE,
                paymentId.toString(),
                eventType,
                objectMapper.writeValueAsString(event),
                null,
                Instant.now(),
                0);
        kafkaTemplate.send(OutboxMessageKafkaConverter.toProducerRecord(message, TOPIC))
                .get(10, TimeUnit.SECONDS);
        return messageId;
    }
}
