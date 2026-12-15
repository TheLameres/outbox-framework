package io.txbox.payment.service.domain;

import jakarta.persistence.CascadeType;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.OneToMany;
import jakarta.persistence.Table;
import jakarta.persistence.UniqueConstraint;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

@Entity
@Table(name = "ledger_transaction", uniqueConstraints = @UniqueConstraint(
        name = "uk_ledger_transaction_payment", columnNames = "payment_id"))
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class LedgerTransactionEntity {

    @Id
    private UUID id;

    @Column(name = "payment_id", nullable = false, updatable = false)
    private UUID paymentId;

    @Column(nullable = false, updatable = false, precision = 19, scale = 2)
    private BigDecimal amount;

    @Column(nullable = false, updatable = false, length = 3)
    private String currency;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    @OneToMany(cascade = CascadeType.ALL, orphanRemoval = true)
    @JoinColumn(name = "transaction_id", nullable = false)
    private List<LedgerEntryEntity> entries;

    public static LedgerTransactionEntity of(UUID paymentId, BigDecimal amount, String currency,
                                             LedgerEntryEntity debit, LedgerEntryEntity credit) {
        var entity = new LedgerTransactionEntity();
        entity.id = UUID.randomUUID();
        entity.paymentId = paymentId;
        entity.amount = amount;
        entity.currency = currency;
        entity.createdAt = Instant.now();
        entity.entries = List.of(debit, credit);
        return entity;
    }
}
