package io.txbox.payment.api;

import com.somecompany.payment.contract.ProviderStatus;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

public record ReconciliationRunResponse(
        UUID id,
        UUID statementId,
        Instant createdAt,
        List<Line> lines,
        List<Break> breaks
) {
    public record Line(UUID paymentId,
                       UUID providerPaymentId,
                       BigDecimal amount,
                       String currency,
                       ProviderStatus externalStatus,
                       ReconciliationStatus classification) {
    }

    public record Break(ReconciliationStatus type,
                        UUID paymentId,
                        UUID providerPaymentId,
                        String details) {
    }
}
