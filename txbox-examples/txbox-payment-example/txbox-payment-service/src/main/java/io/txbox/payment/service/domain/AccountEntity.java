package io.txbox.payment.service.domain;

import io.txbox.payment.api.AccountType;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EntityListeners;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import org.springframework.data.annotation.CreatedDate;
import org.springframework.data.annotation.LastModifiedDate;
import org.springframework.data.jpa.domain.support.AuditingEntityListener;

import java.math.BigDecimal;
import java.time.Instant;

@Entity
@Table(name = "account")
@EntityListeners(AuditingEntityListener.class)
@Getter
@Setter
@NoArgsConstructor
public class AccountEntity {

    @Id
    @Column(name = "id", nullable = false, length = 64)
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

    @CreatedDate
    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    @LastModifiedDate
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
    }

    /** Освобождение активного резерва без изменения posted-остатка. */
    public void release(BigDecimal amount) {
        requireReserved(amount);
        reservedBalance = reservedBalance.subtract(amount);
    }

    public void credit(BigDecimal amount) {
        postedBalance = postedBalance.add(amount);
    }

    private void requireReserved(BigDecimal amount) {
        if (reservedBalance.compareTo(amount) < 0) {
            throw new IllegalStateException(
                    "Reserved balance %s is less than %s on account %s"
                            .formatted(reservedBalance, amount, id));
        }
    }
}
