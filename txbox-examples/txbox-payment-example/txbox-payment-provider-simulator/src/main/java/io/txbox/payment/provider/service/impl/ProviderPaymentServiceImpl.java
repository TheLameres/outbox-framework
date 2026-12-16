package io.txbox.payment.provider.service.impl;

import com.somecompany.payment.contract.ProviderPaymentResponse;
import com.somecompany.payment.contract.ProviderStatus;
import com.somecompany.payment.contract.ProviderStatementResponse;
import com.somecompany.payment.event.PaymentEvents;
import com.somecompany.payment.event.ProviderPaymentEvents;
import io.txbox.payment.provider.domain.ProviderPaymentEntity;
import io.txbox.payment.provider.repository.ProviderPaymentRepository;
import io.txbox.payment.provider.service.ProviderPaymentConflictException;
import io.txbox.payment.provider.service.ProviderPaymentService;
import io.txbox.producer.starter.template.OutboxTemplate;
import java.time.Instant;
import java.util.List;
import java.util.NoSuchElementException;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Slf4j
@Service
@RequiredArgsConstructor
public class ProviderPaymentServiceImpl implements ProviderPaymentService {

    private final ProviderPaymentRepository repository;
    private final OutboxTemplate outboxTemplate;

    @Override
    public void accept(PaymentEvents.ExecutionRequested event) {
        // shortcut: конкурентная вставка одного paymentId с разных партиций упадёт на PK provider_payment;
        // при Kafka key=paymentId все события платежа попадают в одну партицию, а при ручной инъекции
        // дубликат останется в inbox FAILED без повторного accepted.
        if (repository.findForUpdate(event.paymentId()).isPresent()) {
            log.info("Duplicate payment.execution-requested ignored: paymentId={}", event.paymentId());
            return;
        }

        var now = Instant.now();
        var entity = repository.save(ProviderPaymentEntity.accepted(
                event.paymentId(), event.amount(), event.currency(), now));

        outboxTemplate.publish(
                new ProviderPaymentEvents.PaymentAccepted(
                        entity.getPaymentId(), entity.getProviderPaymentId().toString(),
                        entity.getAmount(), entity.getCurrency(), now),
                ProviderPaymentEvents.AGGREGATE_TYPE,
                entity.getPaymentId().toString());
        log.info("Provider payment accepted: paymentId={}, providerPaymentId={}",
                entity.getPaymentId(), entity.getProviderPaymentId());
    }

    @Override
    @Transactional
    public ProviderPaymentResponse succeed(UUID paymentId) {
        var entity = loadForUpdate(paymentId);
        if (entity.getStatus() == ProviderStatus.SUCCEEDED) {
            return toResponse(entity);
        }
        ensureAccepted(entity, ProviderStatus.SUCCEEDED);

        var now = Instant.now();
        entity.complete(ProviderStatus.SUCCEEDED, null, now);
        outboxTemplate.publish(
                new ProviderPaymentEvents.PaymentSucceeded(
                        entity.getPaymentId(), entity.getProviderPaymentId().toString(),
                        entity.getAmount(), entity.getCurrency(), now),
                ProviderPaymentEvents.AGGREGATE_TYPE,
                paymentId.toString());
        log.info("Provider payment succeeded: paymentId={}", paymentId);
        return toResponse(entity);
    }

    @Override
    @Transactional
    public ProviderPaymentResponse reject(UUID paymentId, String reason) {
        var entity = loadForUpdate(paymentId);
        if (entity.getStatus() == ProviderStatus.REJECTED) {
            return toResponse(entity);
        }
        ensureAccepted(entity, ProviderStatus.REJECTED);

        var now = Instant.now();
        entity.complete(ProviderStatus.REJECTED, reason, now);
        outboxTemplate.publish(
                new ProviderPaymentEvents.PaymentRejected(
                        entity.getPaymentId(), entity.getProviderPaymentId().toString(),
                        entity.getAmount(), entity.getCurrency(), reason, now),
                ProviderPaymentEvents.AGGREGATE_TYPE,
                paymentId.toString());
        log.info("Provider payment rejected: paymentId={}, reason={}", paymentId, reason);
        return toResponse(entity);
    }

    @Override
    @Transactional(readOnly = true)
    public List<ProviderPaymentResponse> findAll() {
        return repository.findAllByOrderByAcceptedAtAsc().stream()
                .map(ProviderPaymentServiceImpl::toResponse)
                .toList();
    }

    @Override
    @Transactional(readOnly = true)
    public ProviderStatementResponse currentStatement() {
        var lines = repository.findAllByOrderByAcceptedAtAsc().stream()
                .map(ProviderPaymentServiceImpl::toLine)
                .toList();
        return new ProviderStatementResponse(UUID.randomUUID(), Instant.now(), lines);
    }

    private ProviderPaymentEntity loadForUpdate(UUID paymentId) {
        return repository.findForUpdate(paymentId)
                .orElseThrow(() -> new NoSuchElementException("Provider payment not found: " + paymentId));
    }

    private static ProviderPaymentResponse toResponse(ProviderPaymentEntity entity) {
        return new ProviderPaymentResponse(
                entity.getPaymentId(),
                entity.getProviderPaymentId(),
                entity.getAmount(),
                entity.getCurrency(),
                entity.getStatus(),
                entity.getRejectionReason(),
                entity.getAcceptedAt(),
                entity.getProcessedAt());
    }

    private static ProviderStatementResponse.Line toLine(ProviderPaymentEntity entity) {
        var effectiveAt = entity.getProcessedAt() != null
                ? entity.getProcessedAt()
                : entity.getAcceptedAt();
        return new ProviderStatementResponse.Line(
                entity.getPaymentId(),
                entity.getProviderPaymentId(),
                entity.getAmount(),
                entity.getCurrency(),
                entity.getStatus(),
                effectiveAt);
    }

    private static void ensureAccepted(ProviderPaymentEntity entity, ProviderStatus target) {
        if (entity.getStatus() != ProviderStatus.ACCEPTED) {
            throw new ProviderPaymentConflictException(entity.getPaymentId(), entity.getStatus().name(), target.name());
        }
    }
}
