package io.coffeeshop.barista.repository;

import io.coffeeshop.barista.entity.TicketEntity;
import jakarta.persistence.LockModeType;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface TicketRepository extends JpaRepository<TicketEntity, UUID> {

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select ticket from TicketEntity ticket where ticket.orderId = :orderId")
    Optional<TicketEntity> findForUpdate(@Param("orderId") UUID orderId);
}
