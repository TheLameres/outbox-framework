package io.coffeeshop.inventory.web;

import io.coffeeshop.inventory.repository.ReservationRepository;
import io.coffeeshop.inventory.repository.StockLevelRepository;
import io.coffeeshop.inventory.service.InventoryService;
import io.coffeeshop.inventory.web.dto.CorrectStockRequest;
import io.coffeeshop.inventory.web.dto.ReplenishStockRequest;
import io.coffeeshop.inventory.web.dto.ReservationResponse;
import io.coffeeshop.inventory.web.dto.StockResponse;
import java.util.List;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Sort;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * Чтение склада и ручная коррекция физических остатков без операций саги.
 */
@RestController
@RequestMapping("/api/inventory")
@RequiredArgsConstructor
public class InventoryController {

    private final InventoryService inventoryService;
    private final StockLevelRepository stockLevelRepository;
    private final ReservationRepository reservationRepository;

    @GetMapping("/stock")
    public List<StockResponse> stock() {
        return stockLevelRepository.findAll().stream()
                .map(StockResponse::from)
                .toList();
    }

    @GetMapping("/reservations")
    public List<ReservationResponse> reservations() {
        return reservationRepository.findAll(Sort.by("orderId", "ingredientCode")).stream()
                .map(ReservationResponse::from)
                .toList();
    }

    @PostMapping("/stock/{code}/replenish")
    public StockResponse replenish(@PathVariable("code") String code,
                                   @RequestBody ReplenishStockRequest request) {
        return StockResponse.from(inventoryService.replenish(code, request.amount()));
    }

    @PutMapping("/stock/{code}")
    public StockResponse correctOnHand(@PathVariable("code") String code,
                                       @RequestBody CorrectStockRequest request) {
        return StockResponse.from(inventoryService.correctOnHand(code, request.onHand()));
    }
}
