package io.txbox.payment.service.web;

import io.txbox.payment.api.CreatePaymentRequest;
import io.txbox.payment.api.PaymentApi;
import io.txbox.payment.api.PaymentResponse;
import io.txbox.payment.service.service.PaymentService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.UUID;

@RestController
@RequiredArgsConstructor
public class PaymentController implements PaymentApi {

    private final PaymentService paymentService;

    @Override
    public PaymentResponse create(@RequestHeader("Idempotency-Key") String idempotencyKey,
                                  @Valid @RequestBody CreatePaymentRequest request) {
        return paymentService.create(idempotencyKey, request);
    }

    @Override
    public List<PaymentResponse> list() {
        return paymentService.list();
    }

    @Override
    public PaymentResponse get(@PathVariable UUID id) {
        return paymentService.get(id);
    }
}
