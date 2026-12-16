package io.txbox.payment.service.service;

import io.txbox.payment.service.domain.AccountEntity;
import io.txbox.payment.service.domain.LedgerTransactionEntity;
import io.txbox.payment.service.domain.PaymentEntity;

public interface LedgerService {

    String CLEARING_ACCOUNT_ID = "PROVIDER_CLEARING";

    /**
     * Создаёт сбалансированную операцию Dr CUSTOMER / Cr PROVIDER_CLEARING
     * и двигает остатки. Вызывается только внутри TX завершения платежа.
     */
    void recordSettlement(PaymentEntity payment, AccountEntity sourceAccount);

    /** Проверяет равенство дебета и кредита по каждой валюте до записи. */
    void verifyBalanced(LedgerTransactionEntity transaction);
}
