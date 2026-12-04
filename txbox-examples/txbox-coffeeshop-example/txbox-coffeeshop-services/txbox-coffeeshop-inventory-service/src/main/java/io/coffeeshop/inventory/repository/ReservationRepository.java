package io.coffeeshop.inventory.repository;

import io.coffeeshop.inventory.entity.ReservationEntity;
import jakarta.persistence.LockModeType;
import java.util.List;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface ReservationRepository extends JpaRepository<ReservationEntity, UUID> {

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("""
            SELECT r FROM ReservationEntity r
            WHERE r.orderId = :orderId
            ORDER BY r.ingredientCode
            """)
    List<ReservationEntity> findForUpdateByOrderId(@Param("orderId") UUID orderId);

    boolean existsByOrderId(UUID orderId);
}
