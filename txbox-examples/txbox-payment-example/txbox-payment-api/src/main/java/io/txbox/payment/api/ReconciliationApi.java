package io.txbox.payment.api;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.responses.ApiResponses;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.service.annotation.GetExchange;
import org.springframework.web.service.annotation.HttpExchange;
import org.springframework.web.service.annotation.PostExchange;

import java.util.UUID;

/**
 * HTTP-контракт сверки payment-service с выпиской провайдера: реализуется
 * контроллером txbox-payment-service и пригоден для declarative-клиентов.
 */
@HttpExchange("/api/reconciliations")
@Tag(name = "Reconciliations", description = "Сверка внутренних платежей с выпиской провайдера")
public interface ReconciliationApi {

    @PostExchange("/run")
    @Operation(summary = "Запустить сверку с выпиской провайдера")
    @ApiResponse(responseCode = "200", description = "Результат запуска сверки")
    ReconciliationRunResponse run();

    @GetExchange("/{id}")
    @Operation(summary = "Результат сверки по идентификатору запуска")
    @ApiResponses({
            @ApiResponse(responseCode = "200", description = "Запуск сверки найден"),
            @ApiResponse(responseCode = "404", description = "Запуск сверки не найден")
    })
    ReconciliationRunResponse get(@PathVariable UUID id);
}
