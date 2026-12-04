package io.coffeeshop.core.ui.client.dto;

import java.util.List;

public record PlaceOrderRequest(List<Line> lines) {

    public record Line(String menuItemCode, int quantity) {
    }
}
