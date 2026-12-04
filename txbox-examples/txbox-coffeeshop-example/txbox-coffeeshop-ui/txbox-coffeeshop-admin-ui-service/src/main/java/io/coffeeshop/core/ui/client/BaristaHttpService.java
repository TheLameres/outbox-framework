package io.coffeeshop.core.ui.client;

import io.coffeeshop.core.ui.client.dto.ReasonRequest;
import io.coffeeshop.core.ui.client.dto.TicketResponse;
import java.util.List;
import java.util.UUID;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.service.annotation.GetExchange;
import org.springframework.web.service.annotation.HttpExchange;
import org.springframework.web.service.annotation.PostExchange;

@HttpExchange("/api/barista/tickets")
public interface BaristaHttpService {

    @GetExchange
    List<TicketResponse> tickets();

    @PostExchange("/{orderId}/start")
    TicketResponse start(@PathVariable UUID orderId);

    @PostExchange("/{orderId}/prepared")
    TicketResponse prepared(@PathVariable UUID orderId);

    @PostExchange("/{orderId}/failed")
    TicketResponse fail(@PathVariable UUID orderId, @RequestBody ReasonRequest request);
}
