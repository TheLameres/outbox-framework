package io.coffeeshop.core.ui.client.dto;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

public record ReservationResponse(UUID id,
                                  UUID orderId,
                                  String ingredientCode,
                                  BigDecimal amount,
                                  String unit,
                                  String status,
                                  Instant createdAt) {
}
