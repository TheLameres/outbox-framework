package io.coffeeshop.inventory;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;

/**
 * Сервис склада.
 *
 * <p>Владеет таблицами {@code ingredients}, {@code stock_levels}, {@code reservations}
 * и {@code inventory_order_decisions}. Слушает {@code order.placed},
 * {@code order.cancelled} и {@code barista.drink-prepared}, публикует
 * {@code inventory.reserved} / {@code inventory.rejected} / {@code inventory.released}.
 */
@SpringBootApplication
public class InventoryServiceApplication {

    public static void main(String[] args) {
        SpringApplication.run(InventoryServiceApplication.class, args);
    }
}
