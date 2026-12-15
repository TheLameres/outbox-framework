package io.txbox.payment.service.service;

import io.txbox.payment.service.domain.ProviderStatus;
import org.springframework.web.service.annotation.GetExchange;
import org.springframework.web.service.annotation.HttpExchange;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

/**
 * HTTP-клиент выписки provider-simulator. Вызывается строго ВНЕ транзакций БД.
 */
@HttpExchange
public interface ProviderStatementClient {

    @GetExchange
    ProviderStatement fetchCurrent();

    public record ProviderStatement(UUID statementId, Instant generatedAt, List<StatementItem> lines) {
    }

    public record StatementItem(UUID paymentId,
                                UUID providerPaymentId,
                                BigDecimal amount,
                                String currency,
                                ProviderStatus status,
                                Instant processedAt) {
    }
}
