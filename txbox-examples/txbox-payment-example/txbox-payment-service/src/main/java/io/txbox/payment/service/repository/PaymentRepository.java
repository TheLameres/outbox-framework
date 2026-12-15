package io.txbox.payment.service.repository;

import com.somecompany.payment.domain.PaymentStatus;
import io.txbox.payment.service.domain.PaymentEntity;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface PaymentRepository extends JpaRepository<PaymentEntity, UUID> {

    /**
     * Первый барьер идемпотентности: параллельный запрос с тем же
     * (client_id, idempotency_key) ждёт коммита первой TX на уникальном индексе
     * и получает 0 вставленных строк.
     */
    @Modifying
    @Query(value = """
            INSERT INTO payment (
                id, client_id, idempotency_key, request_hash, source_account_id,
                recipient_reference, amount, currency, status, created_at, updated_at
            ) VALUES (
                :id, :clientId, :idempotencyKey, :requestHash, :sourceAccountId,
                :recipientReference, :amount, :currency, 'CREATED', :now, :now
            )
            ON CONFLICT (client_id, idempotency_key) DO NOTHING
            """, nativeQuery = true)
    int insertIgnore(@Param("id") UUID id,
                     @Param("clientId") String clientId,
                     @Param("idempotencyKey") String idempotencyKey,
                     @Param("requestHash") String requestHash,
                     @Param("sourceAccountId") String sourceAccountId,
                     @Param("recipientReference") String recipientReference,
                     @Param("amount") BigDecimal amount,
                     @Param("currency") String currency,
                     @Param("now") Instant now);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    Optional<PaymentEntity> findWithLockByClientIdAndIdempotencyKey(String clientId, String idempotencyKey);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    Optional<PaymentEntity> findWithLockById(UUID id);

    Optional<PaymentEntity> findByProviderPaymentId(UUID providerPaymentId);

    List<PaymentEntity> findByStatusIn(Collection<PaymentStatus> statuses);
}
