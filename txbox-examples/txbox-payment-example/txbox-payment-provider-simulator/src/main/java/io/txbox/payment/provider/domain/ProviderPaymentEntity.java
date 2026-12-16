package io.txbox.payment.provider.domain;

import com.somecompany.payment.contract.ProviderStatus;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;

@Entity
@Table(name = "provider_payment")
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class ProviderPaymentEntity {

    @Id
    @Column(name = "payment_id")
    private UUID paymentId;

    @Column(name = "provider_payment_id", nullable = false, unique = true)
    private UUID providerPaymentId;

    @Column(nullable = false, precision = 19, scale = 2)
    private BigDecimal amount;

    @Column(nullable = false, length = 3)
    private String currency;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private ProviderStatus status;

    @Column(name = "rejection_reason", length = 500)
    private String rejectionReason;

    @Column(name = "accepted_at", nullable = false)
    private Instant acceptedAt;

    @Column(name = "processed_at")
    private Instant processedAt;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    public static ProviderPaymentEntity accepted(UUID paymentId,
                                                 BigDecimal amount,
                                                 String currency,
                                                 Instant now) {
        var entity = new ProviderPaymentEntity();
        entity.paymentId = paymentId;
        entity.providerPaymentId = UUID.randomUUID();
        entity.amount = amount;
        entity.currency = currency;
        entity.status = ProviderStatus.ACCEPTED;
        entity.acceptedAt = now;
        entity.createdAt = now;
        entity.updatedAt = now;
        return entity;
    }

    public void complete(ProviderStatus terminalStatus, String rejectionReason, Instant now) {
        this.status = terminalStatus;
        this.rejectionReason = rejectionReason;
        this.processedAt = now;
        this.updatedAt = now;
    }
}
