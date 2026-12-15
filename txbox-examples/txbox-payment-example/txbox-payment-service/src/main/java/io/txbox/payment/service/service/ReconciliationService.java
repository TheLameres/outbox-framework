package io.txbox.payment.service.service;

import io.txbox.payment.service.web.dto.ReconciliationRunResponse;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import java.time.Duration;
import java.util.NoSuchElementException;
import java.util.UUID;

/**
 * Оркестрация сверки без общей длинной транзакции: HTTP-запрос выписки идёт вне TX,
 * снимок фиксируется отдельной TX, а каждое восстановление — через стандартные
 * методы {@link PaymentSettlementService} в собственной короткой TX.
 */
@Slf4j
@Service
public class ReconciliationService {

    private final ProviderStatementClient statementClient;
    private final ReconciliationStore store;
    private final PaymentSettlementService settlementService;
    private final Duration gracePeriod;

    public ReconciliationService(ProviderStatementClient statementClient,
                                 ReconciliationStore store,
                                 PaymentSettlementService settlementService,
                                 @Value("${payment.reconciliation.grace-period:5m}") Duration gracePeriod) {
        this.statementClient = statementClient;
        this.store = store;
        this.settlementService = settlementService;
        this.gracePeriod = gracePeriod;
    }

    public ReconciliationRunResponse run() {
        var statement = statementClient.fetchCurrent();
        var staged = store.stage(statement, gracePeriod);

        for (var action : staged.recoveries()) {
            try {
                apply(action);
                store.completeRecovery(staged.runId(), action.paymentId(), true, null);
            } catch (IllegalStateException | NoSuchElementException e) {
                // Конфликт терминалов или денежное расхождение: деньги не меняются,
                // расхождение остаётся break для ручного разбора.
                log.warn("Reconciliation recovery rejected for paymentId={}: {}", action.paymentId(), e.getMessage());
                store.completeRecovery(staged.runId(), action.paymentId(), false, e.getMessage());
            }
        }
        return ReconciliationRunResponse.from(store.findRun(staged.runId()));
    }

    public ReconciliationRunResponse get(UUID id) {
        return ReconciliationRunResponse.from(store.findRun(id));
    }

    private void apply(ReconciliationStore.RecoveryAction action) {
        switch (action.externalStatus()) {
            case ACCEPTED -> settlementService.onAccepted(action.paymentId(), action.providerPaymentId());
            case SUCCEEDED -> settlementService.onSucceeded(action.paymentId(), action.amount(), action.currency());
            case REJECTED -> settlementService.onRejected(
                    action.paymentId(), action.amount(), action.currency(), "Rejected per provider statement");
        }
    }
}
