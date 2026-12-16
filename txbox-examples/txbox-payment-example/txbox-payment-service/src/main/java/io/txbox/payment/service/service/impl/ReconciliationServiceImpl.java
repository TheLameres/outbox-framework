package io.txbox.payment.service.service.impl;

import com.somecompany.payment.contract.ProviderPaymentApi;
import io.txbox.payment.service.service.PaymentSettlementService;
import io.txbox.payment.service.service.ReconciliationService;
import io.txbox.payment.service.service.ReconciliationStore;
import io.txbox.payment.api.ReconciliationRunResponse;
import io.txbox.payment.service.web.mapper.ReconciliationRunResponseMapper;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import java.time.Duration;
import java.util.NoSuchElementException;
import java.util.UUID;

@Slf4j
@Service
public class ReconciliationServiceImpl implements ReconciliationService {

    private final ProviderPaymentApi providerApi;
    private final ReconciliationStore store;
    private final PaymentSettlementService settlementService;
    private final Duration gracePeriod;

    public ReconciliationServiceImpl(ProviderPaymentApi providerApi,
                                     ReconciliationStore store,
                                     PaymentSettlementService settlementService,
                                     @Value("${payment.reconciliation.grace-period:5m}") Duration gracePeriod) {
        this.providerApi = providerApi;
        this.store = store;
        this.settlementService = settlementService;
        this.gracePeriod = gracePeriod;
    }

    @Override
    public ReconciliationRunResponse run() {
        var statement = providerApi.currentStatement();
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
        return ReconciliationRunResponseMapper.toResponse(store.findRun(staged.runId()));
    }

    @Override
    public ReconciliationRunResponse get(UUID id) {
        return ReconciliationRunResponseMapper.toResponse(store.findRun(id));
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
