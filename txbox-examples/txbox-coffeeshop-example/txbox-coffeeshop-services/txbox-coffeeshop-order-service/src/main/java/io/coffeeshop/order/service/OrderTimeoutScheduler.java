package io.coffeeshop.order.service;

import io.coffeeshop.order.repository.OrderRepository;
import java.time.Instant;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.PageRequest;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

@Component
@RequiredArgsConstructor
public class OrderTimeoutScheduler {

    private static final int BATCH_SIZE = 100;

    private final OrderRepository orderRepository;
    private final OrderService orderService;

    @Scheduled(fixedDelayString = "${coffeeshop.saga.timeout-check-interval:1s}")
    public void cancelExpiredOrders() {
        var expiredIds = orderRepository.findExpiredOrderIds(
                Instant.now(), PageRequest.of(0, BATCH_SIZE));
        expiredIds.forEach(orderService::cancelIfExpired);
    }
}
