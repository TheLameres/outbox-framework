package com.somecompany.examples.event;

import io.txbox.core.event.DomainEvent;
import com.somecompany.examples.dto.OrderStatus;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

public sealed interface OrderEvents {

    @DomainEvent(eventType = "OrderCreated")
    record OrderCreated(UUID id,
                        BigDecimal sum,
                        String productName,
                        Instant createdAt) implements OrderEvents {
    }

    @DomainEvent(eventType = "OrderChangeStatus")
    record OrderChangeStatus(UUID id,
                             OrderStatus status,
                             Instant updatedAt) implements OrderEvents {}
}
