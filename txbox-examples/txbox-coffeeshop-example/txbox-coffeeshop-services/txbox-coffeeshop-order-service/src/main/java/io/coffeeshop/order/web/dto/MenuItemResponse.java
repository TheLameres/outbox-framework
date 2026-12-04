package io.coffeeshop.order.web.dto;

import io.coffeeshop.order.entity.MenuItemEntity;
import java.util.UUID;

public record MenuItemResponse(UUID id,
                               String code,
                               String name,
                               String description,
                               MoneyDto price) {

    public static MenuItemResponse from(MenuItemEntity menuItem) {
        return new MenuItemResponse(
                menuItem.getId(),
                menuItem.getCode(),
                menuItem.getName(),
                menuItem.getDescription(),
                MoneyDto.from(menuItem.price()));
    }
}
