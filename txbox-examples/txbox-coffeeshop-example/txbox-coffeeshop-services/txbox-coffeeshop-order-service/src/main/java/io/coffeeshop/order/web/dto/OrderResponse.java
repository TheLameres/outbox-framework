package io.coffeeshop.order.web.dto;

import io.coffeeshop.core.domain.Order;
import io.coffeeshop.core.domain.OrderLine;
import io.coffeeshop.core.event.OrderEvents;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

public record OrderResponse(UUID id,
                            String status,
                            MoneyDto total,
                            Instant placedAt,
                            String failureReason,
                            List<Line> lines,
                            String cancellationReason) {

    public static OrderResponse from(Order order, OrderEvents.CancellationReason cancellationReason) {
        return new OrderResponse(
                order.id(),
                order.status().name(),
                MoneyDto.from(order.total()),
                order.placedAt(),
                order.failureReason(),
                order.lines().stream().map(Line::from).toList(),
                cancellationReason == null ? null : cancellationReason.name());
    }

    public record Line(UUID menuItemId,
                       String name,
                       int quantity,
                       MoneyDto unitPrice) {

        public static Line from(OrderLine line) {
            return new Line(
                    line.menuItemId(),
                    line.name(),
                    line.quantity(),
                    MoneyDto.from(line.unitPrice()));
        }
    }
}
