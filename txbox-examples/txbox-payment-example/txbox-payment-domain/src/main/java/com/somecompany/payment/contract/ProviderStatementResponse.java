package com.somecompany.payment.contract;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

public record ProviderStatementResponse(
        UUID statementId,
        Instant generatedAt,
        List<Line> lines
) {
    public record Line(
            UUID paymentId,
            UUID providerPaymentId,
            BigDecimal amount,
            String currency,
            ProviderStatus status,
            Instant processedAt
    ) {
    }
}
