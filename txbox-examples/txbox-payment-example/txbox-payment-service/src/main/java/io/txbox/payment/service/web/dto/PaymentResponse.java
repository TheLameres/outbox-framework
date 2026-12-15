package io.txbox.payment.service.web.dto;

import com.somecompany.payment.domain.PaymentStatus;
import io.txbox.payment.service.domain.PaymentEntity;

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

    public static PaymentResponse from(PaymentEntity entity) {
        var history = entity.getHistory().stream()
                .map(h -> new StatusChange(h.getFromStatus(), h.getToStatus(), h.getReason(), h.getCreatedAt()))
                .toList();
        return new PaymentResponse(
                entity.getId(),
                entity.getClientId(),
                entity.getIdempotencyKey(),
                entity.getSourceAccountId(),
                entity.getRecipientReference(),
                entity.getAmount(),
                entity.getCurrency(),
                entity.getStatus(),
                entity.getRejectionReason(),
                entity.getProviderPaymentId(),
                entity.getCreatedAt(),
                entity.getUpdatedAt(),
                history);
    }
}
