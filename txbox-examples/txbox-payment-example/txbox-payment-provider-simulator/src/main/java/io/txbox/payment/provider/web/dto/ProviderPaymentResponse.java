package io.txbox.payment.provider.web.dto;

import io.txbox.payment.provider.domain.ProviderPaymentEntity;
import io.txbox.payment.provider.domain.ProviderPaymentStatus;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

public record ProviderPaymentResponse(
        UUID paymentId,
        UUID providerPaymentId,
        BigDecimal amount,
        String currency,
        ProviderPaymentStatus status,
        String rejectionReason,
        Instant acceptedAt,
        Instant processedAt
) {
    public static ProviderPaymentResponse from(ProviderPaymentEntity entity) {
        return new ProviderPaymentResponse(
                entity.getPaymentId(),
                entity.getProviderPaymentId(),
                entity.getAmount(),
                entity.getCurrency(),
                entity.getStatus(),
                entity.getRejectionReason(),
                entity.getAcceptedAt(),
                entity.getProcessedAt());
    }
}
