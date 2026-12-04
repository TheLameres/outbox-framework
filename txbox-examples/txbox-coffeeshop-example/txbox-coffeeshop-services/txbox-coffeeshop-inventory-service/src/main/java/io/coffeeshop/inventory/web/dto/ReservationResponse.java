package io.coffeeshop.inventory.web.dto;

import io.coffeeshop.inventory.entity.ReservationEntity;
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

    public static ReservationResponse from(ReservationEntity entity) {
        return new ReservationResponse(
                entity.getId(),
                entity.getOrderId(),
                entity.getIngredientCode(),
                entity.getAmount(),
                entity.getUnit().name(),
                entity.getStatus().name(),
                entity.getCreatedAt());
    }
}
