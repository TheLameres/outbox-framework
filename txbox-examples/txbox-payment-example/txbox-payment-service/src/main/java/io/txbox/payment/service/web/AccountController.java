package io.txbox.payment.service.web;

import io.txbox.payment.api.AccountApi;
import io.txbox.payment.api.AccountResponse;
import io.txbox.payment.api.CreateAccountRequest;
import io.txbox.payment.service.domain.AccountEntity;
import io.txbox.payment.service.domain.AccountType;
import io.txbox.payment.service.repository.AccountRepository;
import io.txbox.payment.service.service.ConflictException;
import io.txbox.payment.service.web.mapper.AccountResponseMapper;
import lombok.RequiredArgsConstructor;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.data.domain.Sort;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

@RestController
@RequiredArgsConstructor
public class AccountController implements AccountApi {

    private final AccountRepository accountRepository;

    @Override
    public List<AccountResponse> list() {
        return accountRepository.findAll(Sort.by("id")).stream()
                .map(AccountResponseMapper::toResponse)
                .toList();
    }

    @Override
    @ResponseStatus(HttpStatus.CREATED)
    public AccountResponse create(@RequestBody CreateAccountRequest request) {
        validate(request);
        if (accountRepository.existsById(request.accountId())) {
            throw new ConflictException("Account already exists: " + request.accountId());
        }
        try {
            var saved = accountRepository.saveAndFlush(AccountEntity.open(
                    request.accountId(),
                    AccountType.valueOf(request.accountType()),
                    request.currency(),
                    request.postedBalance()));
            return AccountResponseMapper.toResponse(saved);
        } catch (DataIntegrityViolationException e) {
            // Конкурентное создание того же accountId: уникальность обеспечивает первичный ключ.
            throw new ConflictException("Account already exists: " + request.accountId());
        }
    }

    /** Валидация на стороне реализации: контрактный DTO без bean-validation-метаданных. */
    private static void validate(CreateAccountRequest request) {
        var id = request.accountId();
        if (id == null || id.isBlank() || id.length() > 64) {
            throw new IllegalArgumentException("accountId: must be 1..64 non-blank characters");
        }
        if (!AccountType.CUSTOMER.name().equals(request.accountType())
                && !AccountType.CLEARING.name().equals(request.accountType())) {
            throw new IllegalArgumentException("accountType: must be CUSTOMER or CLEARING");
        }
        if (!"RUB".equals(request.currency())) {
            throw new IllegalArgumentException("currency: only RUB is supported");
        }
        if (request.postedBalance() == null || request.postedBalance().signum() < 0) {
            throw new IllegalArgumentException("postedBalance: must be zero or positive");
        }
    }
}
