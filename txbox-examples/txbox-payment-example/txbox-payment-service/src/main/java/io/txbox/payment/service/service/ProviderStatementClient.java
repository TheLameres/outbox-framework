package io.txbox.payment.service.service;

import io.txbox.payment.service.domain.ProviderStatus;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

/**
 * HTTP-клиент выписки provider-simulator. Вызывается строго ВНЕ транзакций БД.
 */
@Component
public class ProviderStatementClient {

    private final RestClient restClient;

    public ProviderStatementClient(@Value("${payment.provider.statement-url}") String statementUrl) {
        this.restClient = RestClient.builder().baseUrl(statementUrl).build();
    }

    public ProviderStatement fetchCurrent() {
        return restClient.get().retrieve().body(ProviderStatement.class);
    }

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
