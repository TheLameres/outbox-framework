package io.coffeeshop.core.ui.client.dto;

import java.util.UUID;

public record MenuItemResponse(UUID id,
                               String code,
                               String name,
                               String description,
                               MoneyDto price) {
}
