package io.txbox.payment.service.web;

import io.txbox.payment.service.repository.AccountRepository;
import io.txbox.payment.service.web.dto.AccountResponse;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Sort;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

@RestController
@RequestMapping("/api/accounts")
@RequiredArgsConstructor
public class AccountController {

    private final AccountRepository accountRepository;

    @GetMapping
    public List<AccountResponse> list() {
        return accountRepository.findAll(Sort.by("id")).stream()
                .map(AccountResponse::from)
                .toList();
    }
}
