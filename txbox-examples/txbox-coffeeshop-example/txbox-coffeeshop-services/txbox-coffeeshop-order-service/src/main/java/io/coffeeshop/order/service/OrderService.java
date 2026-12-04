package io.coffeeshop.order.service;

import io.coffeeshop.core.domain.Order;
import io.coffeeshop.core.domain.OrderLine;
import io.coffeeshop.core.domain.OrderStatus;
import io.coffeeshop.core.event.OrderEvents;
import io.coffeeshop.order.config.SagaProperties;
import io.coffeeshop.order.entity.OrderEntity;
import io.coffeeshop.order.repository.MenuItemRepository;
import io.coffeeshop.order.repository.OrderRepository;
import io.coffeeshop.order.web.dto.MenuItemResponse;
import io.coffeeshop.order.web.dto.OrderResponse;
import io.coffeeshop.order.web.dto.PlaceOrderRequest;
import io.txbox.producer.starter.template.OutboxTemplate;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Прикладной сервис заказов.
 *
 * <p>Каждый метод, меняющий состояние, — одна транзакция: бизнес-запись и запись
 * в outbox коммитятся вместе. Это и есть суть паттерна — событие не может
 * «уехать» без изменения состояния и наоборот.
 *
 * <p>Правила переходов статуса живут в домене ({@link Order}), а не здесь:
 * сервис только загружает, вызывает доменный метод и сохраняет.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class OrderService {

    private final OrderRepository orderRepository;
    private final MenuItemRepository menuItemRepository;
    private final OutboxTemplate outboxTemplate;
    private final SagaProperties sagaProperties;

    /**
     * Оформляет заказ и публикует {@code order.placed} в той же транзакции.
     */
    @Transactional
    public OrderResponse place(PlaceOrderRequest request) {
        var lines = new ArrayList<OrderLine>();
        // Строки события собираем в том же проходе, что и строки заказа:
        // второй проход по запросу потребовал бы повторного чтения меню
        // и сопоставления по индексу, которое ломается при любой правке.
        var eventLines = new ArrayList<OrderEvents.OrderPlaced.Line>();

        for (var requested : request.lines()) {
            var menuItem = menuItemRepository.findByCode(requested.menuItemCode())
                    .orElseThrow(() -> NotFoundException.menuItem(requested.menuItemCode()));

            lines.add(new OrderLine(menuItem.getId(), menuItem.getName(),
                    requested.quantity(), menuItem.price()));

            eventLines.add(new OrderEvents.OrderPlaced.Line(
                    menuItem.getId(),
                    menuItem.getName(),
                    requested.quantity(),
                    menuItem.price(),
                    menuItem.requirements()));
        }

        var now = Instant.now();
        var order = Order.place(UUID.randomUUID(), lines, now);
        var entity = OrderEntity.from(order, now.plus(sagaProperties.inventoryTimeout()));
        orderRepository.save(entity);

        // TX#1: заказ и событие коммитятся одной транзакцией.
        // Доставит событие poller — уже вне этой транзакции.
        outboxTemplate.publish(
                new OrderEvents.OrderPlaced(order.id(), eventLines, order.total(), order.placedAt()),
                OrderEvents.AGGREGATE_TYPE,
                order.id().toString());

        log.info("Order placed: id={}, total={}", order.id(), order.total());
        return toResponse(entity);
    }

    /**
     * Отменяет заказ по инициативе гостя или оператора.
     *
     * <p>{@code order.cancelled} — команда сервису склада освободить резерв.
     */
    @Transactional
    public OrderResponse cancel(UUID orderId, String reason) {
        var entity = loadForUpdate(orderId);
        var cancelled = entity.toDomain().cancel(reason);
        return applyAndPublishCancellation(
                entity, cancelled, OrderEvents.CancellationReason.GUEST_REQUEST, reason);
    }

    /**
     * Приготовить не удалось: заказ отменяется и публикуется {@code order.cancelled},
     * чтобы склад освободил зарезервированные ингредиенты.
     */
    @Transactional
    public void failPreparation(UUID orderId, String reason) {
        var entity = loadForUpdate(orderId);
        if (entity.getStatus().isTerminal()) {
            return;
        }
        var cancelled = entity.toDomain().cancel("preparation failed: " + reason);
        applyAndPublishCancellation(
                entity, cancelled, OrderEvents.CancellationReason.PREPARATION_FAILED, reason);
    }

    // ── переходы, инициированные событиями ────────────────────────────────────

    /**
     * Склад зарезервировал ингредиенты: {@code PLACED -> CONFIRMED}.
     */
    @Transactional
    public void confirm(UUID orderId) {
        var entity = loadForUpdate(orderId);
        if (entity.getStatus() != OrderStatus.PLACED) {
            return;
        }
        var confirmed = entity.toDomain().confirm();
        entity.apply(confirmed);
        entity.awaitBarista(Instant.now().plus(sagaProperties.baristaTimeout()));
        orderRepository.save(entity);
        log.info("Order {}: confirm -> {}", orderId, confirmed.status());
    }

    /**
     * Склад не смог зарезервировать: {@code PLACED -> REJECTED}.
     *
     * <p>Компенсация не публикуется: склад резерв не создавал, освобождать нечего.
     */
    @Transactional
    public void reject(UUID orderId, String reason) {
        var entity = loadForUpdate(orderId);
        if (entity.getStatus() != OrderStatus.PLACED) {
            return;
        }
        var rejected = entity.toDomain().reject(reason);
        entity.apply(rejected);
        entity.setCancellationReason(OrderEvents.CancellationReason.OUT_OF_STOCK);
        entity.clearDeadlines();
        orderRepository.save(entity);
        log.info("Order {}: reject -> {}", orderId, rejected.status());
    }

    /**
     * Бариста начал готовить. Раннее событие подтверждает пропущенный резерв.
     */
    @Transactional
    public void startPreparation(UUID orderId) {
        var entity = loadForUpdate(orderId);
        if (entity.getStatus() == OrderStatus.PREPARING || entity.getStatus().isTerminal()) {
            return;
        }
        var order = entity.toDomain();
        if (order.status() == OrderStatus.PLACED) {
            order = order.confirm();
            entity.awaitBarista(Instant.now().plus(sagaProperties.baristaTimeout()));
        }
        var preparing = order.startPreparing();
        entity.apply(preparing);
        orderRepository.save(entity);
        log.info("Order {}: startPreparation -> {}", orderId, preparing.status());
    }

    /**
     * Напиток готов. Раннее событие сворачивает пропущенные промежуточные переходы.
     */
    @Transactional
    public void markReady(UUID orderId) {
        var entity = loadForUpdate(orderId);
        if (entity.getStatus().isTerminal()) {
            return;
        }
        var order = entity.toDomain();
        if (order.status() == OrderStatus.PLACED) {
            order = order.confirm();
        }
        if (order.status() == OrderStatus.CONFIRMED) {
            order = order.startPreparing();
        }
        var ready = order.markReady();
        entity.apply(ready);
        entity.clearDeadlines();
        orderRepository.save(entity);
        log.info("Order {}: markReady -> {}", orderId, ready.status());
    }

    /**
     * Отменяет заказ, если один из сохранённых deadline всё ещё просрочен под lock.
     */
    @Transactional
    public void cancelIfExpired(UUID orderId) {
        var entity = loadForUpdate(orderId);
        if (entity.getStatus().isTerminal()) {
            return;
        }
        var now = Instant.now();
        String stage = null;
        if (isDue(entity.getInventoryDeadlineAt(), now)) {
            stage = "inventory";
        } else if (isDue(entity.getBaristaDeadlineAt(), now)) {
            stage = "barista";
        }
        if (stage == null) {
            return;
        }
        var details = "timeout waiting for " + stage + " response";
        var cancelled = entity.toDomain().cancel(details);
        applyAndPublishCancellation(
                entity, cancelled, OrderEvents.CancellationReason.TIMEOUT, details);
    }

    // ── чтение ────────────────────────────────────────────────────────────────

    @Transactional(readOnly = true)
    public OrderResponse findById(UUID orderId) {
        return toResponse(load(orderId));
    }

    @Transactional(readOnly = true)
    public List<OrderResponse> findAll() {
        return orderRepository.findAll().stream()
                .map(this::toResponse)
                .toList();
    }

    @Transactional(readOnly = true)
    public List<MenuItemResponse> findMenu() {
        return menuItemRepository.findAll().stream()
                .map(MenuItemResponse::from)
                .toList();
    }

    // ── helpers ───────────────────────────────────────────────────────────────

    private OrderResponse applyAndPublishCancellation(
            OrderEntity entity,
            Order cancelled,
            OrderEvents.CancellationReason reasonCode,
            String details) {

        entity.apply(cancelled);
        entity.setCancellationReason(reasonCode);
        entity.clearDeadlines();
        orderRepository.save(entity);

        outboxTemplate.publish(
                new OrderEvents.OrderCancelled(cancelled.id(), reasonCode, details, Instant.now()),
                OrderEvents.AGGREGATE_TYPE,
                cancelled.id().toString());

        log.info("Order cancelled: id={}, reason={}", cancelled.id(), reasonCode);
        return toResponse(entity);
    }

    private OrderResponse toResponse(OrderEntity entity) {
        return OrderResponse.from(entity.toDomain(), entity.getCancellationReason());
    }

    private OrderEntity load(UUID orderId) {
        return orderRepository.findById(orderId)
                .orElseThrow(() -> NotFoundException.order(orderId));
    }

    private OrderEntity loadForUpdate(UUID orderId) {
        return orderRepository.findForUpdate(orderId)
                .orElseThrow(() -> NotFoundException.order(orderId));
    }

    private static boolean isDue(Instant deadline, Instant now) {
        return deadline != null && !deadline.isAfter(now);
    }
}
