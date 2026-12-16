package io.txbox.payment.provider.web;

import com.somecompany.payment.contract.ProviderPaymentApi;
import com.somecompany.payment.contract.ProviderPaymentResponse;
import com.somecompany.payment.contract.ProviderStatementResponse;
import com.somecompany.payment.contract.RejectPaymentRequest;
import io.txbox.payment.provider.service.ProviderPaymentService;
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
public class ProviderController implements ProviderPaymentApi {

    private final ProviderPaymentService providerPaymentService;

    @Override
    @GetMapping("/payments")
    public List<ProviderPaymentResponse> listPayments() {
        return providerPaymentService.findAll();
    }

    @Override
    @PostMapping("/payments/{paymentId}/succeed")
    public ProviderPaymentResponse succeed(@PathVariable UUID paymentId) {
        return providerPaymentService.succeed(paymentId);
    }

    @Override
    @PostMapping("/payments/{paymentId}/reject")
    public ProviderPaymentResponse reject(@PathVariable UUID paymentId,
                                          @Valid @RequestBody RejectPaymentRequest request) {
        return providerPaymentService.reject(paymentId, request.reason().trim());
    }

    @Override
    @GetMapping("/statements/current")
    public ProviderStatementResponse currentStatement() {
        return providerPaymentService.currentStatement();
    }
}
