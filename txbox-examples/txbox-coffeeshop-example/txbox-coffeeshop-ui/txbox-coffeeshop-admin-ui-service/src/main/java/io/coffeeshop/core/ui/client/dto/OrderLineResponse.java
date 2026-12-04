package io.coffeeshop.core.ui.client.dto;

import java.util.UUID;

public record OrderLineResponse(UUID menuItemId,
                                String name,
                                int quantity,
                                MoneyDto unitPrice) {
}
