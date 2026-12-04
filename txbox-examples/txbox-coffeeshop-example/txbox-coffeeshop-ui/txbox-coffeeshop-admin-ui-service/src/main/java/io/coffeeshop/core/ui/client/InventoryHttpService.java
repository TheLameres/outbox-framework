package io.coffeeshop.core.ui.client;

import io.coffeeshop.core.ui.client.dto.AmountRequest;
import io.coffeeshop.core.ui.client.dto.ReservationResponse;
import io.coffeeshop.core.ui.client.dto.StockCorrectionRequest;
import io.coffeeshop.core.ui.client.dto.StockResponse;
import java.util.List;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.service.annotation.GetExchange;
import org.springframework.web.service.annotation.HttpExchange;
import org.springframework.web.service.annotation.PostExchange;
import org.springframework.web.service.annotation.PutExchange;

@HttpExchange("/api/inventory")
public interface InventoryHttpService {

    @GetExchange("/stock")
    List<StockResponse> stock();

    @GetExchange("/reservations")
    List<ReservationResponse> reservations();

    @PostExchange("/stock/{code}/replenish")
    StockResponse replenish(@PathVariable String code, @RequestBody AmountRequest request);

    @PutExchange("/stock/{code}")
    StockResponse correct(@PathVariable String code, @RequestBody StockCorrectionRequest request);
}
