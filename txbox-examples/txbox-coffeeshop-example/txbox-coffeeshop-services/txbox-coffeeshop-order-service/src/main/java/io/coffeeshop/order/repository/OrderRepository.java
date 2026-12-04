package io.coffeeshop.order.repository;

import io.coffeeshop.order.entity.OrderEntity;
import jakarta.persistence.LockModeType;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface OrderRepository extends JpaRepository<OrderEntity, UUID> {

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select o from OrderEntity o where o.id = :id")
    Optional<OrderEntity> findForUpdate(@Param("id") UUID id);

    @Query("""
            select o.id from OrderEntity o
            where (o.inventoryDeadlineAt is not null and o.inventoryDeadlineAt <= :now)
               or (o.baristaDeadlineAt is not null and o.baristaDeadlineAt <= :now)
            order by o.id
            """)
    List<UUID> findExpiredOrderIds(@Param("now") Instant now, Pageable pageable);
}
