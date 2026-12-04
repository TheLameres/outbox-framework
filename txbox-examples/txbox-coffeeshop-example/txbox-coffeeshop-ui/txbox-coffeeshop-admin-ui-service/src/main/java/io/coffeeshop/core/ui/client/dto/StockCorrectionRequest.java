package io.coffeeshop.core.ui.client.dto;

import java.math.BigDecimal;

public record StockCorrectionRequest(BigDecimal onHand) {
}
