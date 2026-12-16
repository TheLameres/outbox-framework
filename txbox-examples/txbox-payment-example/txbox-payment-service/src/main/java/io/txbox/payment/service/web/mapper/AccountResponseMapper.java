package io.txbox.payment.service.web.mapper;

import io.txbox.payment.api.AccountResponse;
import io.txbox.payment.service.domain.AccountEntity;

/** Маппер счёта в контрактный DTO {@link AccountResponse}. */
public final class AccountResponseMapper {

    private AccountResponseMapper() {
    }

    public static AccountResponse toResponse(AccountEntity entity) {
        return new AccountResponse(
                entity.getId(),
                entity.getAccountType().name(),
                entity.getCurrency(),
                entity.getPostedBalance(),
                entity.getReservedBalance(),
                entity.getAvailableBalance());
    }
}
