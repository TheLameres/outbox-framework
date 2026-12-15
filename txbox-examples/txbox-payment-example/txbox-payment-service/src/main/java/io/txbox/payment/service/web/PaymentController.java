package io.txbox.payment.service.web;

import io.txbox.payment.service.service.PaymentService;
import io.txbox.payment.service.web.dto.CreatePaymentRequest;
import io.txbox.payment.service.web.dto.PaymentResponse;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.UUID;

@RestController
@RequestMapping("/api/payments")
@RequiredArgsConstructor
public class PaymentController {

    private final PaymentService paymentService;

    @PostMapping
    public PaymentResponse create(@RequestHeader("Idempotency-Key") String idempotencyKey,
                                  @Valid @RequestBody CreatePaymentRequest request) {
        return paymentService.create(idempotencyKey, request);
    }

    @GetMapping
    public List<PaymentResponse> list() {
        return paymentService.list();
    }

    @GetMapping("/{id}")
    public PaymentResponse get(@PathVariable UUID id) {
        return paymentService.get(id);
    }
}
