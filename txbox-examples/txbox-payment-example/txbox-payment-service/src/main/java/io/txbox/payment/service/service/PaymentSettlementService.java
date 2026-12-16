package io.txbox.payment.service.service;

import java.math.BigDecimal;
import java.util.UUID;

/**
 * Общие точки входа обработки ответов провайдера: вызываются и из inbox handler'а
 * (внутри TX listener'а), и из сверки (каждый вызов открывает свою короткую TX).
 */
public interface PaymentSettlementService {

    void onAccepted(UUID paymentId, UUID providerPaymentId);

    void onSucceeded(UUID paymentId, BigDecimal amount, String currency);

    void onRejected(UUID paymentId, BigDecimal amount, String currency, String reason);
}
