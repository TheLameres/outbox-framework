package io.coffeeshop.inventory.listener;

import io.coffeeshop.core.event.BaristaEvents;
import io.coffeeshop.inventory.service.InventoryService;
import io.txbox.consumer.annotation.InboxEventHandler;
import io.txbox.consumer.annotation.InboxEventListener;
import io.txbox.consumer.model.InboundEventContext;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;

/**
 * Реакция склада на успешное приготовление.
 * Транзакцию, общую с отметкой inbox, открывает {@code InboxKafkaListener}.
 */
@InboxEventListener(source = BaristaEvents.AGGREGATE_TYPE)
@Slf4j
@RequiredArgsConstructor
public class InventoryBaristaListener {

    private final InventoryService inventoryService;

    @InboxEventHandler(eventType = "barista.drink-prepared")
    public void onDrinkPrepared(BaristaEvents.DrinkPrepared event, InboundEventContext context) {
        log.info("barista.drink-prepared: order={}, messageId={}",
                event.orderId(), context.messageId());
        inventoryService.consume(event.orderId());
    }
}
