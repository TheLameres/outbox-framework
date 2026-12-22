package io.txbox.payment.service.repository.conflict;

import io.txbox.payment.api.CreatePaymentRequest;
import io.txbox.payment.service.PaymentServiceApplication;
import io.txbox.payment.service.TestContainersConfiguration;
import io.txbox.payment.service.domain.PaymentEntity;
import io.txbox.payment.service.domain.PaymentEntity_;
import io.txbox.payment.service.repository.PaymentRepository;
import io.txbox.payment.service.repository.conflict.api.OnConflict;
import io.txbox.payment.service.repository.conflict.api.OnConflictValues;
import jakarta.persistence.EntityManager;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.sql.Timestamp;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.HexFormat;
import java.util.UUID;
import org.hibernate.Session;
import org.jspecify.annotations.NonNull;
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
                "logging.level.org.hibernate.SQL=DEBUG",
                "logging.level.org.hibernate.orm.jdbc.bind=trace",
        })
@Import(TestContainersConfiguration.class)
class CriteriaInsertOnConflictTest {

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

    private static @NonNull PaymentEntity getPaymentEntity() {
        var idempotencyKey = "key-a";
        var request = new CreatePaymentRequest("c1", "acc-tight", new BigDecimal("100.00"), "RUB", "INV-A");
        var clientId = request.clientId().trim();
        var accountId = request.sourceAccountId().trim();
        var amount = request.amount().setScale(2, RoundingMode.UNNECESSARY);
        var hash = requestHash(clientId, accountId, amount.toPlainString(), request.currency(),
                request.recipientReference());
        // rejectionReason/providerPaymentId не заполнены — покрываем null-ветку значений.
        return PaymentEntity.create(clientId, idempotencyKey, hash, accountId,
                request.recipientReference(), amount, request.currency());
    }

    @Test
    @Transactional
    @Rollback
    void saveOnConflictDoNothing() {
        var paymentEntity = getPaymentEntity();

        jdbcTemplate.update("""
                INSERT INTO account (id, account_type, currency, posted_balance, reserved_balance, created_at, updated_at)
                VALUES ('acc-tight', 'CUSTOMER', 'RUB', 100.00, 0.00, now(), now())
                """);

        assertThat(paymentRepository.saveOnConflictDoNothing(paymentEntity, "uk_payment_client_idempotency")).isOne();
        assertThat(paymentRepository.saveOnConflictDoNothing(paymentEntity, "uk_payment_client_idempotency")).isZero();

    }

    @Test
    @Transactional
    @Rollback
    void saveOnConflictDoUpdate() {
        var paymentEntity = getPaymentEntity();

        jdbcTemplate.update("""
                INSERT INTO account (
                    id, account_type, currency,
                    posted_balance, reserved_balance,
                    created_at, updated_at
                )
                VALUES (
                    'acc-tight', 'CUSTOMER', 'RUB',
                    100.00, 0.00, now(), now()
                )
                """);

        // Первая операция — INSERT
        paymentRepository.saveOnConflict(
                paymentEntity,
                onConflict -> onConflict
                        .conflictOnConstraint("uk_payment_client_idempotency")
                        .doNothing()
        );

        var newUpdatedAt = Instant.parse("2026-12-22T18:00:00Z");

        // Вторая операция — UPDATE при конфликте
        paymentRepository.saveOnConflict(
                paymentEntity,
                onConflict -> onConflict
                        .conflictOnConstraint("uk_payment_client_idempotency")
                        .doUpdate(update -> update.set(
                                PaymentEntity_.updatedAt,
                                OnConflictValues.value(newUpdatedAt)
                        ))
        );

        var actualUpdatedAt = jdbcTemplate.queryForObject(
                """
                        SELECT updated_at
                        FROM payment
                        WHERE idempotency_key = ?
                        """,
                Timestamp.class,
                paymentEntity.getIdempotencyKey()
        );

        assertThat(newUpdatedAt).isEqualTo(actualUpdatedAt.toInstant());
    }


}
