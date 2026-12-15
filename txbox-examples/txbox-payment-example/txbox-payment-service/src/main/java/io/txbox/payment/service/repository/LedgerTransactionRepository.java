package io.txbox.payment.service.repository;

import io.txbox.payment.service.domain.LedgerTransactionEntity;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Optional;
import java.util.UUID;

public interface LedgerTransactionRepository extends JpaRepository<LedgerTransactionEntity, UUID> {

    boolean existsByPaymentId(UUID paymentId);

    @EntityGraph(attributePaths = "entries")
    Optional<LedgerTransactionEntity> findByPaymentId(UUID paymentId);
}
