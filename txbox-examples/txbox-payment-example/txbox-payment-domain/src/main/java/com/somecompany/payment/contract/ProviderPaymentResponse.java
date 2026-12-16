package com.somecompany.payment.contract;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

public record ProviderPaymentResponse(
        UUID paymentId,
        UUID providerPaymentId,
        BigDecimal amount,
        String currency,
        ProviderStatus status,
        String rejectionReason,
        Instant acceptedAt,
        Instant processedAt
) {
}
