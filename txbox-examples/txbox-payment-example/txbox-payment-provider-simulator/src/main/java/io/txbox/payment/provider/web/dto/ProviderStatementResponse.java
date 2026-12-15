package io.txbox.payment.provider.web.dto;

import io.txbox.payment.provider.domain.ProviderPaymentEntity;
import io.txbox.payment.provider.domain.ProviderPaymentStatus;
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
            ProviderPaymentStatus status,
            Instant processedAt
    ) {
        public static Line from(ProviderPaymentEntity entity) {
            var effectiveAt = entity.getProcessedAt() != null
                    ? entity.getProcessedAt()
                    : entity.getAcceptedAt();
            return new Line(
                    entity.getPaymentId(),
                    entity.getProviderPaymentId(),
                    entity.getAmount(),
                    entity.getCurrency(),
                    entity.getStatus(),
                    effectiveAt);
        }
    }
}
