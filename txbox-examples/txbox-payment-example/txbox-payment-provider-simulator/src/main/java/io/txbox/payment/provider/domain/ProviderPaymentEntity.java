package io.txbox.payment.provider.domain;

import com.somecompany.payment.contract.ProviderStatus;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EntityListeners;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import jakarta.persistence.UniqueConstraint;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import org.springframework.data.annotation.CreatedDate;
import org.springframework.data.annotation.LastModifiedDate;
import org.springframework.data.jpa.domain.support.AuditingEntityListener;

@Entity
@Table(name = "provider_payment", uniqueConstraints = @UniqueConstraint(
        name = "uk_provider_payment_provider_id", columnNames = "provider_payment_id"))
@EntityListeners(AuditingEntityListener.class)
@Getter
@Setter
@NoArgsConstructor
public class ProviderPaymentEntity {

    @Id
    @Column(name = "payment_id", nullable = false)
    private UUID paymentId;

    @Column(name = "provider_payment_id", nullable = false)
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

    @CreatedDate
    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    @LastModifiedDate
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
        return entity;
    }

    public void complete(ProviderStatus terminalStatus, String rejectionReason, Instant now) {
        // Повторное завершение (дубликат команды) не должно перезаписывать терминальный статус.
        if (status != ProviderStatus.ACCEPTED) {
            throw new IllegalStateException(
                    "Provider payment %s is already in terminal status %s".formatted(paymentId, status));
        }
        this.status = terminalStatus;
        this.rejectionReason = rejectionReason;
        this.processedAt = now;
    }
}
