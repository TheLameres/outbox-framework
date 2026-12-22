package io.txbox.payment.service.repository;

import io.txbox.payment.api.CreatePaymentRequest;
import io.txbox.payment.service.PaymentServiceApplication;
import io.txbox.payment.service.TestContainersConfiguration;
import io.txbox.payment.service.domain.PaymentEntity;
import io.txbox.payment.service.repository.PaymentRepository;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.HexFormat;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.annotation.Rollback;
import org.springframework.transaction.annotation.Transactional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.within;

@SpringBootTest(
        classes = PaymentServiceApplication.class,
        properties = {
                "spring.kafka.consumer.auto-offset-reset=earliest",
                "txbox.consumer.kafka.group-id=payment-service-test-${random.uuid}",
                "txbox.consumer.kafka.poll-timeout-ms=1000",
                "payment.provider.base-url=http://localhost:1",
                "logging.level.org.hibernate.SQL=DEBUG"
        })
@Import(TestContainersConfiguration.class)
class PaymentRepositoryCustomImplTest {

    @Autowired
    PaymentRepository paymentRepository;

    @Autowired
    JdbcTemplate jdbcTemplate;

    private static String requestHash(String clientId, String accountId, String amount,
                                      String currency, String recipientReference) {
        var canonical = "%s|%s|%s|%s|%s".formatted(clientId, accountId, amount, currency, recipientReference);
        try {
            var digest = MessageDigest.getInstance("SHA-256")
                    .digest(canonical.getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(digest);
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 is not available", e);
        }
    }

    @Test
    @Transactional
    @Rollback
    void saveOnConflictDoNothing() {
        var idempotencyKey = "key-a";
        var request = new CreatePaymentRequest("c1", "acc-tight", new BigDecimal("100.00"), "RUB", "INV-A");
        var clientId = request.clientId().trim();
        var accountId = request.sourceAccountId().trim();
        var amount = request.amount().setScale(2, RoundingMode.UNNECESSARY);
        var hash = requestHash(clientId, accountId, amount.toPlainString(), request.currency(),
                request.recipientReference());
        var paymentEntity = PaymentEntity.create(clientId, idempotencyKey, hash, accountId,
                request.recipientReference(), amount, request.currency());

        paymentEntity.setId(UUID.randomUUID());
        paymentEntity.setCreatedAt(Instant.now());
        paymentEntity.setUpdatedAt(Instant.now());

        jdbcTemplate.update("""
                INSERT INTO account (id, account_type, currency, posted_balance, reserved_balance, created_at, updated_at)
                VALUES ('acc-tight', 'CUSTOMER', 'RUB', 100.00, 0.00, now(), now())
                """);

        assertThat(paymentRepository.saveOnConflictDoNothing(paymentEntity, "uk_payment_client_idempotency")).isNotZero();
        assertThat(paymentRepository.saveOnConflictDoNothing(paymentEntity, "uk_payment_client_idempotency")).isZero();

        var rows = jdbcTemplate.queryForList(
                "SELECT id, status, created_at FROM payment WHERE client_id = ? AND idempotency_key = ?",
                clientId, idempotencyKey);
        assertThat(rows).hasSize(1);
        var row = rows.getFirst();
        assertThat(row.get("id")).isEqualTo(paymentEntity.getId());
        assertThat(row.get("status")).isEqualTo("CREATED");
        // PG timestamptz хранит микросекунды: createdAt сверяем с точностью до миллисекунды.
        assertThat(((java.sql.Timestamp) row.get("created_at")).toInstant())
                .isCloseTo(paymentEntity.getCreatedAt(), within(1, ChronoUnit.MILLIS));
    }
}