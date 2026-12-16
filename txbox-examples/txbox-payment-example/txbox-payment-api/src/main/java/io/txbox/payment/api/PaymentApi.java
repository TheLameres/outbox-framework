package io.txbox.payment.api;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.responses.ApiResponses;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.service.annotation.GetExchange;
import org.springframework.web.service.annotation.HttpExchange;
import org.springframework.web.service.annotation.PostExchange;

import java.util.List;
import java.util.UUID;

/**
 * HTTP-контракт платежей payment-service: реализуется контроллером
 * txbox-payment-service и пригоден для declarative-клиентов других сервисов.
 */
@HttpExchange("/api/payments")
@Tag(name = "Payments", description = "Идемпотентное создание платежей и просмотр статусов")
public interface PaymentApi {

    @PostExchange
    @Operation(summary = "Создать платёж",
            description = "Идемпотентно создаёт платёж по Idempotency-Key и резервирует средства")
    @ApiResponses({
            @ApiResponse(responseCode = "200", description = "Платёж создан или повторён"),
            @ApiResponse(responseCode = "400", description = "Невалидный запрос"),
            @ApiResponse(responseCode = "409", description = "Idempotency-Key уже использован с другим запросом")
    })
    PaymentResponse create(@RequestHeader("Idempotency-Key") String idempotencyKey,
                           @Valid @RequestBody CreatePaymentRequest request);

    @GetExchange
    @Operation(summary = "Список платежей")
    @ApiResponse(responseCode = "200", description = "Список платежей")
    List<PaymentResponse> list();

    @GetExchange("/{id}")
    @Operation(summary = "Платёж по идентификатору")
    @ApiResponses({
            @ApiResponse(responseCode = "200", description = "Платёж найден"),
            @ApiResponse(responseCode = "404", description = "Платёж не найден")
    })
    PaymentResponse get(@PathVariable UUID id);
}
