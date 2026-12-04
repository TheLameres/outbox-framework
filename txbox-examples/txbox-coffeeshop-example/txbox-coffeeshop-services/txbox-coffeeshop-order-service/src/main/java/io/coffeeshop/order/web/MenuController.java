package io.coffeeshop.order.web;

import io.coffeeshop.order.service.OrderService;
import io.coffeeshop.order.web.dto.MenuItemResponse;
import java.util.List;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/menu")
@RequiredArgsConstructor
public class MenuController {

    private final OrderService orderService;

    @GetMapping
    public List<MenuItemResponse> findAll() {
        return orderService.findMenu();
    }
}
