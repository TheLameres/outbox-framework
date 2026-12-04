package io.coffeeshop.core.ui;

import io.coffeeshop.core.ui.client.BaristaHttpService;
import io.coffeeshop.core.ui.client.InventoryHttpService;
import io.coffeeshop.core.ui.client.OrderHttpService;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.web.service.registry.ImportHttpServices;

@SpringBootApplication
@ImportHttpServices(group = "order", types = OrderHttpService.class)
@ImportHttpServices(group = "inventory", types = InventoryHttpService.class)
@ImportHttpServices(group = "barista", types = BaristaHttpService.class)
public class UiServiceApplication {

    public static void main(String[] args) {
        SpringApplication.run(UiServiceApplication.class, args);
    }

}
