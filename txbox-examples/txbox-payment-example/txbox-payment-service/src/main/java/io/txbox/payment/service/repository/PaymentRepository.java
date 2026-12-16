package io.txbox.payment.service.repository;

import com.somecompany.payment.domain.PaymentStatus;
import io.txbox.payment.service.domain.PaymentEntity;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;

import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface PaymentRepository extends JpaRepository<PaymentEntity, UUID>, PaymentRepositoryCustom {

    Optional<PaymentEntity> findByClientIdAndIdempotencyKey(String clientId, String idempotencyKey);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    Optional<PaymentEntity> findWithLockById(UUID id);

    Optional<PaymentEntity> findByProviderPaymentId(UUID providerPaymentId);

    List<PaymentEntity> findByStatusIn(Collection<PaymentStatus> statuses);
}
