package io.coffeeshop.core.ui.client.dto;

import java.time.Instant;
import java.util.UUID;

public record TicketResponse(UUID id,
                             UUID orderId,
                             String ticketNo,
                             String status,
                             String failureReason,
                             Instant createdAt,
                             Instant startedAt,
                             Instant preparedAt) {
}
