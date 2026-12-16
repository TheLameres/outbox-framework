package io.txbox.payment.api;

import com.somecompany.payment.domain.PaymentStatus;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

public record PaymentResponse(
        UUID id,
        String clientId,
        String idempotencyKey,
        String sourceAccountId,
        String recipientReference,
        BigDecimal amount,
        String currency,
        PaymentStatus status,
        String rejectionReason,
        UUID providerPaymentId,
        Instant createdAt,
        Instant updatedAt,
        List<StatusChange> history
) {
    public record StatusChange(PaymentStatus fromStatus,
                               PaymentStatus toStatus,
                               String reason,
                               Instant createdAt) {
    }
}
