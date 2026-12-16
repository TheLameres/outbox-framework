package io.txbox.payment.service.web.dto;

import com.somecompany.payment.contract.ProviderStatus;
import io.txbox.payment.service.domain.ReconciliationRunEntity;
import io.txbox.payment.service.domain.ReconciliationStatus;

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

    public static ReconciliationRunResponse from(ReconciliationRunEntity run) {
        var lines = run.getLines().stream()
                .map(l -> new Line(l.getPaymentId(), l.getProviderPaymentId(), l.getAmount(),
                        l.getCurrency(), l.getExternalStatus(), l.getClassification()))
                .toList();
        var breaks = run.getBreaks().stream()
                .map(b -> new Break(b.getBreakType(), b.getPaymentId(), b.getProviderPaymentId(), b.getDetails()))
                .toList();
        return new ReconciliationRunResponse(run.getId(), run.getStatementId(), run.getCreatedAt(), lines, breaks);
    }
}
