package io.txbox.payment.service.repository;

import io.txbox.payment.service.domain.StatementLineEntity;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Collection;
import java.util.List;
import java.util.UUID;

public interface StatementLineRepository extends JpaRepository<StatementLineEntity, UUID> {

    List<StatementLineEntity> findByStatementIdAndProviderPaymentIdIn(
            UUID statementId, Collection<UUID> providerPaymentIds);
}
