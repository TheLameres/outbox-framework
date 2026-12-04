package io.coffeeshop.barista.web;

import io.coffeeshop.barista.entity.TicketEntity;
import io.coffeeshop.barista.service.BaristaService;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * Очередь и ручные действия бариста.
 */
@RestController
@RequestMapping("/api/barista")
@RequiredArgsConstructor
public class BaristaController {

    private final BaristaService baristaService;

    public record TicketResponse(UUID id, UUID orderId, String ticketNo, String status,
                                 Instant createdAt, Instant startedAt, Instant preparedAt,
                                 String failureReason) {

        static TicketResponse from(TicketEntity ticket) {
            return new TicketResponse(ticket.getId(), ticket.getOrderId(), ticket.getTicketNo(),
                    ticket.getStatus().name(), ticket.getCreatedAt(), ticket.getStartedAt(),
                    ticket.getPreparedAt(), ticket.getFailureReason());
        }
    }

    public record FailTicketRequest(
            @NotBlank(message = "reason is required") String reason) {
    }

    @GetMapping("/tickets")
    public List<TicketResponse> tickets() {
        return baristaService.tickets().stream().map(TicketResponse::from).toList();
    }

    @PostMapping("/tickets/{orderId}/start")
    public TicketResponse start(@PathVariable UUID orderId) {
        return TicketResponse.from(baristaService.start(orderId));
    }

    @PostMapping("/tickets/{orderId}/prepared")
    public TicketResponse prepared(@PathVariable UUID orderId) {
        return TicketResponse.from(baristaService.prepared(orderId));
    }

    @PostMapping("/tickets/{orderId}/failed")
    public TicketResponse failed(@PathVariable UUID orderId,
                                 @Valid @RequestBody FailTicketRequest request) {
        return TicketResponse.from(baristaService.fail(orderId, request.reason()));
    }
}
