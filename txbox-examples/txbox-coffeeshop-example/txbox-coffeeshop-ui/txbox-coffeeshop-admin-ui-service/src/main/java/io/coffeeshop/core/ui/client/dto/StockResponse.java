package io.coffeeshop.core.ui.client.dto;

import java.math.BigDecimal;

public record StockResponse(String ingredientCode,
                            String unit,
                            BigDecimal onHand,
                            BigDecimal reserved,
                            BigDecimal available) {
}
