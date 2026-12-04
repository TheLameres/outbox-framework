package io.coffeeshop.inventory.web.dto;

import java.math.BigDecimal;

public record CorrectStockRequest(BigDecimal onHand) {
}
