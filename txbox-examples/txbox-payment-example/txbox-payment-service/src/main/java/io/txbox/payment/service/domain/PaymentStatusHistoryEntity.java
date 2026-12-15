package io.txbox.payment.service.domain;

import com.somecompany.payment.domain.PaymentStatus;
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
@Table(name = "payment_status_history")
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class PaymentStatusHistoryEntity {

    @Id
    private UUID id;

    @Enumerated(EnumType.STRING)
    @Column(name = "from_status", length = 20)
    private PaymentStatus fromStatus;

    @Enumerated(EnumType.STRING)
    @Column(name = "to_status", nullable = false, length = 20)
    private PaymentStatus toStatus;

    @Column(length = 500)
    private String reason;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    public static PaymentStatusHistoryEntity of(PaymentStatus fromStatus, PaymentStatus toStatus, String reason) {
        var entity = new PaymentStatusHistoryEntity();
        entity.id = UUID.randomUUID();
        entity.fromStatus = fromStatus;
        entity.toStatus = toStatus;
        entity.reason = reason;
        entity.createdAt = Instant.now();
        return entity;
    }
}
