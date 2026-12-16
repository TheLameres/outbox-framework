package io.txbox.payment.service.service;

import io.txbox.payment.service.web.dto.CreatePaymentRequest;
import io.txbox.payment.service.web.dto.PaymentResponse;

import java.util.List;
import java.util.UUID;

public interface PaymentService {

    /**
     * Идемпотентно создаёт платёж, резервирует средства и публикует команду
     * в outbox в одной локальной транзакции.
     */
    PaymentResponse create(String idempotencyKey, CreatePaymentRequest request);

    List<PaymentResponse> list();

    PaymentResponse get(UUID id);
}
