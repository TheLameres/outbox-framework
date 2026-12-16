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
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequiredArgsConstructor
public class ProviderController implements ProviderPaymentApi {

    private final ProviderPaymentService providerPaymentService;

    @Override
    public List<ProviderPaymentResponse> listPayments() {
        return providerPaymentService.findAll();
    }

    @Override
    public ProviderPaymentResponse succeed(@PathVariable UUID paymentId) {
        return providerPaymentService.succeed(paymentId);
    }

    @Override
    public ProviderPaymentResponse reject(@PathVariable UUID paymentId,
                                          @Valid @RequestBody RejectPaymentRequest request) {
        return providerPaymentService.reject(paymentId, request.reason().trim());
    }

    @Override
    public ProviderStatementResponse currentStatement() {
        return providerPaymentService.currentStatement();
    }
}
