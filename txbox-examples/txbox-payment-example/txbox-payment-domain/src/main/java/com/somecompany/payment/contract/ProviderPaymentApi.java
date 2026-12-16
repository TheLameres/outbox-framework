package com.somecompany.payment.contract;

import java.util.List;
import java.util.UUID;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.service.annotation.GetExchange;
import org.springframework.web.service.annotation.HttpExchange;
import org.springframework.web.service.annotation.PostExchange;

/**
 * Общий HTTP-контракт провайдера платежей: реализуется provider-simulator
 * (MVC-контроллером) и потребляется payment-service (declarative-клиентом).
 */
@HttpExchange("/api/provider")
public interface ProviderPaymentApi {

    @GetExchange("/payments")
    List<ProviderPaymentResponse> listPayments();

    @PostExchange("/payments/{paymentId}/succeed")
    ProviderPaymentResponse succeed(@PathVariable UUID paymentId);

    @PostExchange("/payments/{paymentId}/reject")
    ProviderPaymentResponse reject(@PathVariable UUID paymentId, @RequestBody RejectPaymentRequest request);

    @GetExchange("/statements/current")
    ProviderStatementResponse currentStatement();
}
