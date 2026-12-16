package io.txbox.payment.api;

import java.math.BigDecimal;

/**
 * Запрос на открытие счёта. Резерв не принимается: новый счёт всегда
 * создаётся с нулевым резервом. Валидация — на стороне реализации.
 */
public record CreateAccountRequest(
        String accountId,
        String accountType,
        String currency,
        BigDecimal postedBalance
) {
}
