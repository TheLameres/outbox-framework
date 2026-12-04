package io.coffeeshop.core.ui.client;

import io.coffeeshop.core.ui.client.dto.MenuItemResponse;
import io.coffeeshop.core.ui.client.dto.OrderResponse;
import io.coffeeshop.core.ui.client.dto.PlaceOrderRequest;
import io.coffeeshop.core.ui.client.dto.ReasonRequest;
import java.util.List;
import java.util.UUID;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.service.annotation.GetExchange;
import org.springframework.web.service.annotation.HttpExchange;
import org.springframework.web.service.annotation.PostExchange;

@HttpExchange("/api")
public interface OrderHttpService {

    @GetExchange("/menu")
    List<MenuItemResponse> menu();

    @GetExchange("/orders")
    List<OrderResponse> orders();

    @GetExchange("/orders/{id}")
    OrderResponse order(@PathVariable UUID id);

    @PostExchange("/orders")
    OrderResponse place(@RequestBody PlaceOrderRequest request);

    @PostExchange("/orders/{id}/cancel")
    OrderResponse cancel(@PathVariable UUID id, @RequestBody ReasonRequest request);
}
