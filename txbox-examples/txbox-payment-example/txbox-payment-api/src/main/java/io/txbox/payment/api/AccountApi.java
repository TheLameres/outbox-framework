package io.txbox.payment.api;

import jakarta.validation.Valid;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.responses.ApiResponses;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.service.annotation.GetExchange;
import org.springframework.web.service.annotation.HttpExchange;
import org.springframework.web.service.annotation.PostExchange;

import java.util.List;

/**
 * HTTP-контракт счетов payment-service: реализуется контроллером
 * txbox-payment-service и пригоден для declarative-клиентов других сервисов.
 */
@HttpExchange("/api/accounts")
@Tag(name = "Accounts", description = "Счета и остатки payment-service")
public interface AccountApi {

    @GetExchange
    @Operation(summary = "Список счетов и остатков")
    @ApiResponse(responseCode = "200", description = "Список счетов")
    List<AccountResponse> list();

    @PostExchange
    @ResponseStatus(HttpStatus.CREATED)
    @Operation(summary = "Открыть счёт",
            description = "Создаёт счёт с нулевым резервом; уникальность по строковому accountId")
    @ApiResponses({
            @ApiResponse(responseCode = "201", description = "Счёт создан"),
            @ApiResponse(responseCode = "400", description = "Невалидный запрос"),
            @ApiResponse(responseCode = "409", description = "Счёт с таким accountId уже существует")
    })
    AccountResponse create(@Valid @RequestBody CreateAccountRequest request);
}
