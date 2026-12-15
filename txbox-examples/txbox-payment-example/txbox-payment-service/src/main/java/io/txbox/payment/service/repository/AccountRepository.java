package io.txbox.payment.service.repository;

import io.txbox.payment.service.domain.AccountEntity;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.Optional;

public interface AccountRepository extends JpaRepository<AccountEntity, String> {

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    Optional<AccountEntity> findWithLockById(String id);

    /**
     * Единственный условный UPDATE резерва: проверка доступного остатка и изменение
     * атомарны на уровне строки PostgreSQL, без предварительного SELECT.
     */
    @Modifying
    @Query("""
            UPDATE AccountEntity a
            SET a.reservedBalance = a.reservedBalance + :amount,
                a.updatedAt = :now
            WHERE a.id = :id
              AND a.postedBalance - a.reservedBalance >= :amount
            """)
    int tryReserve(@Param("id") String id,
                   @Param("amount") BigDecimal amount,
                   @Param("now") Instant now);
}
