package io.txbox.payment.service.web.mapper;

import io.txbox.payment.api.PaymentResponse;
import io.txbox.payment.service.domain.PaymentEntity;
import io.txbox.payment.service.domain.PaymentStatusHistoryEntity;

/** Маппер платежа в контрактный DTO {@link PaymentResponse}. */
public final class PaymentResponseMapper {

    private PaymentResponseMapper() {
    }

    public static PaymentResponse toResponse(PaymentEntity entity) {
        var history = entity.getHistory().stream()
                .map(PaymentResponseMapper::toStatusChange)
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

    private static PaymentResponse.StatusChange toStatusChange(PaymentStatusHistoryEntity h) {
        return new PaymentResponse.StatusChange(
                h.getFromStatus(), h.getToStatus(), h.getReason(), h.getCreatedAt());
    }
}
