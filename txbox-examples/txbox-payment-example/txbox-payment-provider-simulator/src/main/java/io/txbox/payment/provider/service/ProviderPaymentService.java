package io.txbox.payment.provider.service;

import com.somecompany.payment.event.PaymentEvents;
import com.somecompany.payment.event.ProviderPaymentEvents;
import io.txbox.payment.provider.domain.ProviderPaymentEntity;
import io.txbox.payment.provider.domain.ProviderPaymentStatus;
import io.txbox.payment.provider.repository.ProviderPaymentRepository;
import io.txbox.payment.provider.web.dto.ProviderPaymentResponse;
import io.txbox.payment.provider.web.dto.ProviderStatementResponse;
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
public class ProviderPaymentService {

    private final ProviderPaymentRepository repository;
    private final OutboxTemplate outboxTemplate;

    /**
     * Вызывается из inbox handler'а внутри транзакции listener'а:
     * создание ACCEPTED и outbox-событие коммитятся вместе с отметкой inbox.
     */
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

    @Transactional
    public ProviderPaymentResponse succeed(UUID paymentId) {
        var entity = loadForUpdate(paymentId);
        if (entity.getStatus() == ProviderPaymentStatus.SUCCEEDED) {
            return ProviderPaymentResponse.from(entity);
        }
        ensureAccepted(entity, ProviderPaymentStatus.SUCCEEDED);

        var now = Instant.now();
        entity.complete(ProviderPaymentStatus.SUCCEEDED, null, now);
        outboxTemplate.publish(
                new ProviderPaymentEvents.PaymentSucceeded(
                        entity.getPaymentId(), entity.getProviderPaymentId().toString(),
                        entity.getAmount(), entity.getCurrency(), now),
                ProviderPaymentEvents.AGGREGATE_TYPE,
                paymentId.toString());
        log.info("Provider payment succeeded: paymentId={}", paymentId);
        return ProviderPaymentResponse.from(entity);
    }

    @Transactional
    public ProviderPaymentResponse reject(UUID paymentId, String reason) {
        var entity = loadForUpdate(paymentId);
        if (entity.getStatus() == ProviderPaymentStatus.REJECTED) {
            return ProviderPaymentResponse.from(entity);
        }
        ensureAccepted(entity, ProviderPaymentStatus.REJECTED);

        var now = Instant.now();
        entity.complete(ProviderPaymentStatus.REJECTED, reason, now);
        outboxTemplate.publish(
                new ProviderPaymentEvents.PaymentRejected(
                        entity.getPaymentId(), entity.getProviderPaymentId().toString(),
                        entity.getAmount(), entity.getCurrency(), reason, now),
                ProviderPaymentEvents.AGGREGATE_TYPE,
                paymentId.toString());
        log.info("Provider payment rejected: paymentId={}, reason={}", paymentId, reason);
        return ProviderPaymentResponse.from(entity);
    }

    @Transactional(readOnly = true)
    public List<ProviderPaymentResponse> findAll() {
        return repository.findAllByOrderByAcceptedAtAsc().stream()
                .map(ProviderPaymentResponse::from)
                .toList();
    }

    @Transactional(readOnly = true)
    public ProviderStatementResponse currentStatement() {
        var lines = repository.findAllByOrderByAcceptedAtAsc().stream()
                .map(ProviderStatementResponse.Line::from)
                .toList();
        return new ProviderStatementResponse(UUID.randomUUID(), Instant.now(), lines);
    }

    private ProviderPaymentEntity loadForUpdate(UUID paymentId) {
        return repository.findForUpdate(paymentId)
                .orElseThrow(() -> new NoSuchElementException("Provider payment not found: " + paymentId));
    }

    private static void ensureAccepted(ProviderPaymentEntity entity, ProviderPaymentStatus target) {
        if (entity.getStatus() != ProviderPaymentStatus.ACCEPTED) {
            throw new ProviderPaymentConflictException(entity.getPaymentId(), entity.getStatus().name(), target.name());
        }
    }
}
