package io.txbox.payment.service.domain;

import com.somecompany.payment.domain.PaymentStatus;
import jakarta.persistence.CascadeType;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EntityListeners;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.FetchType;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.OneToMany;
import jakarta.persistence.OrderBy;
import jakarta.persistence.PrePersist;
import jakarta.persistence.Table;
import jakarta.persistence.UniqueConstraint;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import lombok.ToString;
import org.springframework.data.annotation.CreatedDate;
import org.springframework.data.annotation.LastModifiedDate;
import org.springframework.data.jpa.domain.support.AuditingEntityListener;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

@Entity
@Table(name = "payment", uniqueConstraints = @UniqueConstraint(
        name = "uk_payment_client_idempotency",
        columnNames = {"client_id", "idempotency_key"}))
@EntityListeners(AuditingEntityListener.class)
@Getter
@Setter
@NoArgsConstructor
@ToString
public class PaymentEntity {

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    @Column(name = "id", nullable = false)
    private UUID id;

    @Column(name = "client_id", nullable = false, updatable = false, length = 64)
    private String clientId;

    @Column(name = "idempotency_key", nullable = false, updatable = false, length = 128)
    private String idempotencyKey;

    @Column(name = "request_hash", nullable = false, updatable = false, length = 64)
    private String requestHash;

    @Column(name = "source_account_id", nullable = false, updatable = false, length = 64)
    private String sourceAccountId;

    @Column(name = "recipient_reference", nullable = false, updatable = false)
    private String recipientReference;

    @Column(nullable = false, updatable = false, precision = 19, scale = 2)
    private BigDecimal amount;

    @Column(nullable = false, updatable = false, length = 3)
    private String currency;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private PaymentStatus status;

    @Column(name = "rejection_reason", length = 500)
    private String rejectionReason;

    @Column(name = "provider_payment_id")
    private UUID providerPaymentId;

    @CreatedDate
    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    @LastModifiedDate
    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    @OneToMany(cascade = CascadeType.ALL, orphanRemoval = true, fetch = FetchType.LAZY)
    @JoinColumn(name = "payment_id", nullable = false)
    @OrderBy("createdAt ASC")
    @ToString.Exclude
    private List<PaymentStatusHistoryEntity> history = new ArrayList<>();

    public static PaymentEntity create(String clientId, String idempotencyKey, String requestHash,
                                       String sourceAccountId, String recipientReference,
                                       BigDecimal amount, String currency) {
        var entity = new PaymentEntity();
        entity.clientId = clientId;
        entity.idempotencyKey = idempotencyKey;
        entity.requestHash = requestHash;
        entity.sourceAccountId = sourceAccountId;
        entity.recipientReference = recipientReference;
        entity.amount = amount;
        entity.currency = currency;
        entity.status = PaymentStatus.CREATED;
        return entity;
    }

    public void reserve() {
        transition(PaymentStatus.RESERVED, null);
    }

    public void markProcessing(UUID providerPaymentId) {
        transition(PaymentStatus.PROCESSING, null);
        this.providerPaymentId = providerPaymentId;
    }

    public void complete() {
        transition(PaymentStatus.COMPLETED, null);
    }

    public void reject(String reason) {
        transition(PaymentStatus.REJECTED, reason);
        this.rejectionReason = reason;
    }

    private void transition(PaymentStatus target, String reason) {
        if (!status.canTransitionTo(target)) {
            throw new IllegalStateException(
                    "Invalid payment transition %s -> %s for %s".formatted(status, target, id));
        }
        history.add(PaymentStatusHistoryEntity.of(status, target, reason));
        status = target;
    }
}
