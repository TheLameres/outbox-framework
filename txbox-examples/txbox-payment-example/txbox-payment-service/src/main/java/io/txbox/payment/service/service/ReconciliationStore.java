package io.txbox.payment.service.service;

import com.somecompany.payment.contract.ProviderStatus;
import com.somecompany.payment.contract.ProviderStatementResponse;
import com.somecompany.payment.domain.PaymentStatus;
import io.txbox.payment.service.domain.PaymentEntity;
import io.txbox.payment.service.domain.ReconciliationBreakEntity;
import io.txbox.payment.service.domain.ReconciliationRunEntity;
import io.txbox.payment.service.domain.ReconciliationStatus;
import io.txbox.payment.service.domain.StatementLineEntity;
import io.txbox.payment.service.repository.PaymentRepository;
import io.txbox.payment.service.repository.ReconciliationRunRepository;
import io.txbox.payment.service.repository.StatementLineRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.NoSuchElementException;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * Короткие транзакции сохранения снимка выписки и итогов сверки. Между ними
 * выполняются восстановления через {@link PaymentSettlementService} в отдельных TX.
 */
@Component
@RequiredArgsConstructor
public class ReconciliationStore {

    private final ReconciliationRunRepository runRepository;
    private final StatementLineRepository statementLineRepository;
    private final PaymentRepository paymentRepository;

    public record RecoveryAction(UUID paymentId,
                                 UUID providerPaymentId,
                                 ProviderStatus externalStatus,
                                 BigDecimal amount,
                                 String currency) {
    }

    public record StagedRun(UUID runId, List<RecoveryAction> recoveries) {
    }

    @Transactional
    public StagedRun stage(ProviderStatementResponse statement, Duration gracePeriod) {
        var run = ReconciliationRunEntity.of(statement.statementId());
        var incoming = statement.lines() == null ? List.<ProviderStatementResponse.Line>of() : statement.lines();

        // Идемпотентный повторный импорт той же строки выписки не создаёт дубликат.
        var existing = incoming.isEmpty()
                ? new HashSet<UUID>()
                : statementLineRepository.findByStatementIdAndProviderPaymentIdIn(
                        statement.statementId(),
                        incoming.stream().map(ProviderStatementResponse.Line::providerPaymentId).toList())
                .stream()
                .map(StatementLineEntity::getProviderPaymentId)
                .collect(Collectors.toCollection(HashSet::new));

        var payments = paymentRepository.findAll();
        var byId = payments.stream().collect(Collectors.toMap(PaymentEntity::getId, Function.identity()));
        var byProviderId = payments.stream()
                .filter(p -> p.getProviderPaymentId() != null)
                .collect(Collectors.toMap(PaymentEntity::getProviderPaymentId, Function.identity()));
        var lineCounts = incoming.stream()
                .filter(l -> l.paymentId() != null)
                .collect(Collectors.groupingBy(ProviderStatementResponse.Line::paymentId, Collectors.counting()));

        var recoveries = new ArrayList<RecoveryAction>();
        var matchedPaymentIds = new HashSet<UUID>();

        for (var item : incoming) {
            if (!existing.add(item.providerPaymentId())) {
                continue;
            }
            var line = StatementLineEntity.of(statement.statementId(), item.paymentId(), item.providerPaymentId(),
                    item.amount(), item.currency(), item.status(), item.processedAt());
            run.addLine(line);

            var payment = item.paymentId() != null ? byId.get(item.paymentId()) : null;
            if (payment == null) {
                payment = byProviderId.get(item.providerPaymentId());
            }
            if (payment == null) {
                classify(run, line, ReconciliationStatus.MISSING_INTERNAL, "Payment is absent internally");
            } else if (lineCounts.getOrDefault(item.paymentId(), 1L) > 1) {
                classify(run, line, ReconciliationStatus.DUPLICATE, "Multiple statement lines for paymentId");
            } else if (moneyMismatch(payment, item)) {
                classify(run, line, ReconciliationStatus.AMOUNT_MISMATCH,
                        "Internal %s %s vs statement %s %s".formatted(payment.getAmount(), payment.getCurrency(),
                                item.amount(), item.currency()));
            } else if (terminalConflict(payment, item.status())) {
                classify(run, line, ReconciliationStatus.STATUS_MISMATCH,
                        "Terminal internal %s vs statement %s".formatted(payment.getStatus(), item.status()));
            } else {
                matchedPaymentIds.add(payment.getId());
                if (needsRecovery(payment, item.status())) {
                    recoveries.add(new RecoveryAction(payment.getId(), item.providerPaymentId(),
                            item.status(), item.amount(), item.currency()));
                }
            }
        }

        // MISSING_EXTERNAL только для активных платежей старше grace period; автоотказ запрещён.
        var cutoff = Instant.now().minus(gracePeriod);
        payments.stream()
                .filter(p -> p.getStatus() == PaymentStatus.RESERVED || p.getStatus() == PaymentStatus.PROCESSING)
                .filter(p -> !matchedPaymentIds.contains(p.getId()))
                .filter(p -> p.getCreatedAt().isBefore(cutoff))
                .forEach(p -> run.addBreak(ReconciliationBreakEntity.of(
                        ReconciliationStatus.MISSING_EXTERNAL, p.getId(), p.getProviderPaymentId(),
                        "Active payment is absent in provider statement")));

        var saved = runRepository.save(run);
        return new StagedRun(saved.getId(), List.copyOf(recoveries));
    }

    @Transactional
    public void completeRecovery(UUID runId, UUID paymentId, boolean success, String failureReason) {
        var run = runRepository.findById(runId)
                .orElseThrow(() -> new NoSuchElementException("Reconciliation run not found: " + runId));
        run.getLines().stream()
                .filter(l -> paymentId.equals(l.getPaymentId()))
                .findFirst()
                .ifPresent(line -> {
                    if (success) {
                        classify(run, line, ReconciliationStatus.MATCHED, null);
                    } else {
                        classify(run, line, ReconciliationStatus.STATUS_MISMATCH, failureReason);
                    }
                });
    }

    @Transactional(readOnly = true)
    public ReconciliationRunEntity findRun(UUID id) {
        var run = runRepository.findById(id)
                .orElseThrow(() -> new NoSuchElementException("Reconciliation run not found: " + id));
        run.getLines().size();
        run.getBreaks().size();
        return run;
    }

    private static void classify(ReconciliationRunEntity run, StatementLineEntity line,
                                 ReconciliationStatus status, String details) {
        line.setClassification(status);
        if (status != ReconciliationStatus.MATCHED) {
            run.addBreak(ReconciliationBreakEntity.of(status, line.getPaymentId(), line.getProviderPaymentId(), details));
        }
    }

    private static boolean moneyMismatch(PaymentEntity payment, ProviderStatementResponse.Line item) {
        return payment.getAmount().compareTo(item.amount()) != 0
                || !payment.getCurrency().equals(item.currency());
    }

    private static boolean terminalConflict(PaymentEntity payment, ProviderStatus external) {
        if (!payment.getStatus().isTerminal()) {
            return false;
        }
        var expected = payment.getStatus() == PaymentStatus.COMPLETED
                ? ProviderStatus.SUCCEEDED
                : ProviderStatus.REJECTED;
        return expected != external;
    }

    private static boolean needsRecovery(PaymentEntity payment, ProviderStatus external) {
        return switch (external) {
            case ACCEPTED -> payment.getStatus() == PaymentStatus.RESERVED;
            case SUCCEEDED, REJECTED -> !payment.getStatus().isTerminal();
        };
    }
}
