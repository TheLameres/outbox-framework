package io.txbox.payment.service.repository;

import io.txbox.payment.service.domain.ReconciliationRunEntity;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.UUID;

public interface ReconciliationRunRepository extends JpaRepository<ReconciliationRunEntity, UUID> {
}
