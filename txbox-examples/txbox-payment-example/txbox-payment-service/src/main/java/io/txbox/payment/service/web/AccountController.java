package io.txbox.payment.service.web;

import io.txbox.payment.api.AccountApi;
import io.txbox.payment.api.AccountResponse;
import io.txbox.payment.api.CreateAccountRequest;
import io.txbox.payment.service.service.AccountService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

@RestController
@RequiredArgsConstructor
public class AccountController implements AccountApi {

    private final AccountService accountService;

    @Override
    public List<AccountResponse> list() {
        return accountService.list();
    }

    @Override
    public AccountResponse create(@Valid @RequestBody CreateAccountRequest request) {
        return accountService.create(request);
    }
}
