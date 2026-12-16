package io.txbox.payment.service.domain;

import com.somecompany.payment.contract.ProviderStatus;
import io.txbox.payment.api.ReconciliationStatus;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import jakarta.persistence.UniqueConstraint;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

@Entity
@Table(name = "statement_line", uniqueConstraints = @UniqueConstraint(
        name = "uk_statement_line_provider",
        columnNames = {"statement_id", "provider_payment_id"}))
@Getter
@Setter
@NoArgsConstructor
public class StatementLineEntity {

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    @Column(name = "id", nullable = false)
    private UUID id;

    @Column(name = "statement_id", nullable = false, updatable = false)
    private UUID statementId;

    @Column(name = "payment_id", updatable = false)
    private UUID paymentId;

    @Column(name = "provider_payment_id", nullable = false, updatable = false)
    private UUID providerPaymentId;

    @Column(nullable = false, updatable = false, precision = 19, scale = 2)
    private BigDecimal amount;

    @Column(nullable = false, updatable = false, length = 3)
    private String currency;

    @Enumerated(EnumType.STRING)
    @Column(name = "external_status", nullable = false, updatable = false, length = 20)
    private ProviderStatus externalStatus;

    @Column(name = "processed_at", updatable = false)
    private Instant processedAt;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 30)
    private ReconciliationStatus classification;

    public static StatementLineEntity of(UUID statementId, UUID paymentId, UUID providerPaymentId,
                                         BigDecimal amount, String currency, ProviderStatus externalStatus,
                                         Instant processedAt) {
        var entity = new StatementLineEntity();
        entity.statementId = statementId;
        entity.paymentId = paymentId;
        entity.providerPaymentId = providerPaymentId;
        entity.amount = amount;
        entity.currency = currency;
        entity.externalStatus = externalStatus;
        entity.processedAt = processedAt;
        entity.classification = ReconciliationStatus.MATCHED;
        return entity;
    }

    /** Пересверка уже записанной строки выписки. */
    public void reclassify(ReconciliationStatus classification) {
        this.classification = classification;
    }
}
