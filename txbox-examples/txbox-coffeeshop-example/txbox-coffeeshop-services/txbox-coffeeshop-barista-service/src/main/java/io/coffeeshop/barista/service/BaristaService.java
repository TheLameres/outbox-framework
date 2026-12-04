package io.coffeeshop.barista.service;

import io.coffeeshop.barista.entity.TicketEntity;
import io.coffeeshop.barista.repository.TicketRepository;
import io.coffeeshop.core.event.BaristaEvents;
import io.txbox.producer.starter.template.OutboxTemplate;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Ручной жизненный цикл тикета бариста.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class BaristaService {

    private final TicketRepository ticketRepository;
    private final OutboxTemplate outboxTemplate;

    /**
     * Создаёт тикет, который ждёт ручного действия бариста.
     */
    @Transactional
    public void createTicket(UUID orderId) {
        if (ticketRepository.findForUpdate(orderId).isPresent()) {
            log.info("Ticket already exists for order {}, skipping", orderId);
            return;
        }

        // shortcut: создание и tombstone рассчитаны на concurrency=1 и одну реплику;
        // перед масштабированием добавить обработку конкурентной вставки без retry unique violation.
        var ticket = TicketEntity.queued(orderId, ticketNo(orderId));
        ticketRepository.save(ticket);
        log.info("Ticket queued: order={}, ticket={}", orderId, ticket.getTicketNo());
    }

    @Transactional
    public TicketEntity start(UUID orderId) {
        var ticket = lockedTicket(orderId);
        requireStatus(ticket, TicketEntity.Status.QUEUED, "start");

        var now = Instant.now();
        ticket.setStatus(TicketEntity.Status.PREPARING);
        ticket.setStartedAt(now);
        outboxTemplate.publish(
                new BaristaEvents.DrinkStarted(orderId, ticket.getTicketNo(), now),
                BaristaEvents.AGGREGATE_TYPE,
                orderId.toString());

        log.info("Drink started: order={}, ticket={}", orderId, ticket.getTicketNo());
        return ticket;
    }

    @Transactional
    public TicketEntity prepared(UUID orderId) {
        var ticket = lockedTicket(orderId);
        requireStatus(ticket, TicketEntity.Status.PREPARING, "mark prepared");

        var now = Instant.now();
        ticket.setStatus(TicketEntity.Status.PREPARED);
        ticket.setPreparedAt(now);
        outboxTemplate.publish(
                new BaristaEvents.DrinkPrepared(orderId, ticket.getTicketNo(), now),
                BaristaEvents.AGGREGATE_TYPE,
                orderId.toString());

        log.info("Drink prepared: order={}, ticket={}", orderId, ticket.getTicketNo());
        return ticket;
    }

    @Transactional
    public TicketEntity fail(UUID orderId, String reason) {
        if (reason == null || reason.isBlank()) {
            throw new IllegalArgumentException("reason must not be blank");
        }
        var failureReason = reason.trim();
        var ticket = lockedTicket(orderId);
        requireStatus(ticket, TicketEntity.Status.PREPARING, "fail");

        var now = Instant.now();
        ticket.setStatus(TicketEntity.Status.FAILED);
        ticket.setFailureReason(failureReason);
        outboxTemplate.publish(
                new BaristaEvents.DrinkPreparationFailed(orderId, failureReason, now),
                BaristaEvents.AGGREGATE_TYPE,
                orderId.toString());

        log.info("Drink preparation failed: order={}, ticket={}", orderId, ticket.getTicketNo());
        return ticket;
    }

    /**
     * Закрывает активный тикет или создаёт терминальный tombstone без исходящего события.
     */
    @Transactional
    public void cancelTicket(UUID orderId, String reason) {
        var existing = ticketRepository.findForUpdate(orderId);
        if (existing.isEmpty()) {
            var tombstone = TicketEntity.cancelled(orderId, ticketNo(orderId), reason);
            ticketRepository.save(tombstone);
            log.info("Cancelled ticket tombstone created for order {}", orderId);
            return;
        }

        var ticket = existing.get();
        switch (ticket.getStatus()) {
            case QUEUED, PREPARING -> {
                ticket.setStatus(TicketEntity.Status.CANCELLED);
                ticket.setFailureReason(reason);
                log.info("Ticket cancelled: order={}, ticket={}", orderId, ticket.getTicketNo());
            }
            case PREPARED, FAILED, CANCELLED -> log.info("Terminal ticket unchanged for cancelled order {}", orderId);
        }
    }

    @Transactional(readOnly = true)
    public List<TicketEntity> tickets() {
        return ticketRepository.findAll();
    }

    private TicketEntity lockedTicket(UUID orderId) {
        return ticketRepository.findForUpdate(orderId)
                .orElseThrow(() -> new TicketNotFoundException(orderId));
    }

    private static void requireStatus(TicketEntity ticket, TicketEntity.Status expected, String action) {
        if (ticket.getStatus() != expected) {
            throw new TicketStateException("Cannot %s ticket for order %s in status %s".formatted(
                    action, ticket.getOrderId(), ticket.getStatus()));
        }
    }

    private static String ticketNo(UUID orderId) {
        return "T-" + String.format("%04d", Math.abs(orderId.hashCode() % 10_000));
    }
}
