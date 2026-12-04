package io.coffeeshop.inventory.web.dto;

import java.math.BigDecimal;

public record ReplenishStockRequest(BigDecimal amount) {
}
