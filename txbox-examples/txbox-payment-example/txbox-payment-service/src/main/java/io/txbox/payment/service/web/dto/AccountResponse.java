package io.txbox.payment.service.web.dto;

import io.txbox.payment.service.domain.AccountEntity;

import java.math.BigDecimal;

public record AccountResponse(
        String accountId,
        String accountType,
        String currency,
        BigDecimal postedBalance,
        BigDecimal reservedBalance,
        BigDecimal availableBalance
) {
    public static AccountResponse from(AccountEntity entity) {
        return new AccountResponse(
                entity.getId(),
                entity.getAccountType().name(),
                entity.getCurrency(),
                entity.getPostedBalance(),
                entity.getReservedBalance(),
                entity.getAvailableBalance());
    }
}
