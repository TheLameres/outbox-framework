package io.coffeeshop.core.ui.client.dto;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

public record OrderResponse(UUID id,
                            String status,
                            List<OrderLineResponse> lines,
                            MoneyDto total,
                            Instant placedAt,
                            String cancellationReason,
                            String failureReason) {
}
