package io.txbox.payment.api;

import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.PositiveOrZero;
import jakarta.validation.constraints.Size;

import java.math.BigDecimal;

/**
 * Запрос на открытие счёта. Резерв не принимается: новый счёт всегда
 * создаётся с нулевым резервом.
 */
public record CreateAccountRequest(
        @NotBlank @Size(max = 64) String accountId,
        @NotNull AccountType accountType,
        @NotBlank @Pattern(regexp = "RUB", message = "only RUB is supported") String currency,
        @NotNull @PositiveOrZero @Digits(integer = 17, fraction = 2) BigDecimal postedBalance
) {
}
