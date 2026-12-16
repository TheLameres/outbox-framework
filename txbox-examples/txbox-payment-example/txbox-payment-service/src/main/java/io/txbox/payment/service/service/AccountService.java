package io.txbox.payment.service.service;

import io.txbox.payment.api.AccountResponse;
import io.txbox.payment.api.CreateAccountRequest;

import java.util.List;

public interface AccountService {

    List<AccountResponse> list();

    /**
     * Открывает счёт: уникальность по строковому accountId, резерв всегда нулевой.
     */
    AccountResponse create(CreateAccountRequest request);
}
