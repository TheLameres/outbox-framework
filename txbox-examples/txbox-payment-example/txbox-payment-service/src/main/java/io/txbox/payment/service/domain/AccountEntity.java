package io.txbox.payment.service.domain;

import io.txbox.payment.api.AccountType;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;

import java.math.BigDecimal;
import java.time.Instant;

@Entity
@Table(name = "account")
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class AccountEntity {

    @Id
    @Column(length = 64)
    private String id;

    @Enumerated(EnumType.STRING)
    @Column(name = "account_type", nullable = false, length = 20)
    private AccountType accountType;

    @Column(nullable = false, length = 3)
    private String currency;

    @Column(name = "posted_balance", nullable = false, precision = 19, scale = 2)
    private BigDecimal postedBalance;

    @Column(name = "reserved_balance", nullable = false, precision = 19, scale = 2)
    private BigDecimal reservedBalance;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    /** Новый счёт: резерв всегда нулевой, он возникает только из жизненного цикла платежа. */
    public static AccountEntity open(String id, AccountType accountType, String currency, BigDecimal postedBalance) {
        var entity = new AccountEntity();
        entity.id = id;
        entity.accountType = accountType;
        entity.currency = currency;
        entity.postedBalance = postedBalance;
        entity.reservedBalance = BigDecimal.ZERO;
        entity.createdAt = Instant.now();
        entity.updatedAt = Instant.now();
        return entity;
    }

    public BigDecimal getAvailableBalance() {
        return postedBalance.subtract(reservedBalance);
    }

    /** Списание ранее зарезервированных средств при успешном платеже. */
    public void settle(BigDecimal amount) {
        requireReserved(amount);
        postedBalance = postedBalance.subtract(amount);
        reservedBalance = reservedBalance.subtract(amount);
        updatedAt = Instant.now();
    }

    /** Освобождение активного резерва без изменения posted-остатка. */
    public void release(BigDecimal amount) {
        requireReserved(amount);
        reservedBalance = reservedBalance.subtract(amount);
        updatedAt = Instant.now();
    }

    public void credit(BigDecimal amount) {
        postedBalance = postedBalance.add(amount);
        updatedAt = Instant.now();
    }

    private void requireReserved(BigDecimal amount) {
        if (reservedBalance.compareTo(amount) < 0) {
            throw new IllegalStateException(
                    "Reserved balance %s is less than %s on account %s"
                            .formatted(reservedBalance, amount, id));
        }
    }
}
