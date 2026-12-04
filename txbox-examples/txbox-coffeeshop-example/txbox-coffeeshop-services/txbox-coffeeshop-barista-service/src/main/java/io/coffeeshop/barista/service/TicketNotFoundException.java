package io.coffeeshop.barista.service;

import java.util.UUID;

public class TicketNotFoundException extends RuntimeException {

    public TicketNotFoundException(UUID orderId) {
        super("Ticket not found for order " + orderId);
    }
}
