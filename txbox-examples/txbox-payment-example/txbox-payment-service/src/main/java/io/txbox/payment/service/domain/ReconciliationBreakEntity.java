package io.txbox.payment.service.domain;

import io.txbox.payment.api.ReconciliationStatus;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;

import java.time.Instant;
import java.util.UUID;

@Entity
@Table(name = "reconciliation_break")
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class ReconciliationBreakEntity {

    @Id
    private UUID id;

    @Enumerated(EnumType.STRING)
    @Column(name = "break_type", nullable = false, updatable = false, length = 30)
    private ReconciliationStatus breakType;

    @Column(name = "payment_id", updatable = false)
    private UUID paymentId;

    @Column(name = "provider_payment_id", updatable = false)
    private UUID providerPaymentId;

    @Column(length = 500)
    private String details;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    public static ReconciliationBreakEntity of(ReconciliationStatus breakType, UUID paymentId,
                                               UUID providerPaymentId, String details) {
        var entity = new ReconciliationBreakEntity();
        entity.id = UUID.randomUUID();
        entity.breakType = breakType;
        entity.paymentId = paymentId;
        entity.providerPaymentId = providerPaymentId;
        entity.details = details;
        entity.createdAt = Instant.now();
        return entity;
    }
}
