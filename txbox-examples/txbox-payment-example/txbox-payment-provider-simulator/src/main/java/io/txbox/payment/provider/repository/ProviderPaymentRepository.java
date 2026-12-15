package io.txbox.payment.provider.repository;

import io.txbox.payment.provider.domain.ProviderPaymentEntity;
import jakarta.persistence.LockModeType;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface ProviderPaymentRepository extends JpaRepository<ProviderPaymentEntity, UUID> {

    Optional<ProviderPaymentEntity> findByPaymentId(UUID paymentId);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select p from ProviderPaymentEntity p where p.paymentId = :paymentId")
    Optional<ProviderPaymentEntity> findForUpdate(@Param("paymentId") UUID paymentId);

    List<ProviderPaymentEntity> findAllByOrderByAcceptedAtAsc();
}
