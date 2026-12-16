package io.txbox.payment.api;

import java.math.BigDecimal;

public record AccountResponse(
        String accountId,
        String accountType,
        String currency,
        BigDecimal postedBalance,
        BigDecimal reservedBalance,
        BigDecimal availableBalance
) {
}
