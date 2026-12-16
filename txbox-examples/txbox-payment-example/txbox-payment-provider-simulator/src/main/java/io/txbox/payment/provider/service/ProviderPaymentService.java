package io.txbox.payment.provider.service;

import com.somecompany.payment.contract.ProviderPaymentResponse;
import com.somecompany.payment.contract.ProviderStatementResponse;
import com.somecompany.payment.event.PaymentEvents;

import java.util.List;
import java.util.UUID;

public interface ProviderPaymentService {

    /**
     * Вызывается из inbox handler'а внутри транзакции listener'а:
     * создание ACCEPTED и outbox-событие коммитятся вместе с отметкой inbox.
     */
    void accept(PaymentEvents.ExecutionRequested event);

    ProviderPaymentResponse succeed(UUID paymentId);

    ProviderPaymentResponse reject(UUID paymentId, String reason);

    List<ProviderPaymentResponse> findAll();

    ProviderStatementResponse currentStatement();
}
