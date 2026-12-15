package io.txbox.payment.provider.web;

import io.txbox.payment.provider.service.ProviderPaymentService;
import io.txbox.payment.provider.web.dto.ProviderPaymentResponse;
import io.txbox.payment.provider.web.dto.ProviderStatementResponse;
import io.txbox.payment.provider.web.dto.RejectPaymentRequest;
import jakarta.validation.Valid;
import java.util.List;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/provider")
@RequiredArgsConstructor
public class ProviderController {

    private final ProviderPaymentService providerPaymentService;

    @GetMapping("/payments")
    public List<ProviderPaymentResponse> listPayments() {
        return providerPaymentService.findAll();
    }

    @PostMapping("/payments/{paymentId}/succeed")
    public ProviderPaymentResponse succeed(@PathVariable UUID paymentId) {
        return providerPaymentService.succeed(paymentId);
    }

    @PostMapping("/payments/{paymentId}/reject")
    public ProviderPaymentResponse reject(@PathVariable UUID paymentId,
                                          @Valid @RequestBody RejectPaymentRequest request) {
        return providerPaymentService.reject(paymentId, request.reason().trim());
    }

    @GetMapping("/statements/current")
    public ProviderStatementResponse currentStatement() {
        return providerPaymentService.currentStatement();
    }
}
