package io.txbox.payment.service.service.impl;

import io.txbox.payment.api.AccountResponse;
import io.txbox.payment.api.CreateAccountRequest;
import io.txbox.payment.service.domain.AccountEntity;
import io.txbox.payment.service.repository.AccountRepository;
import io.txbox.payment.service.service.AccountService;
import io.txbox.payment.service.service.ConflictException;
import io.txbox.payment.service.web.mapper.AccountResponseMapper;
import lombok.RequiredArgsConstructor;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.data.domain.Sort;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;

@Service
@RequiredArgsConstructor
public class AccountServiceImpl implements AccountService {

    private final AccountRepository accountRepository;

    @Override
    @Transactional(readOnly = true)
    public List<AccountResponse> list() {
        return accountRepository.findAll(Sort.by("id")).stream()
                .map(AccountResponseMapper::toResponse)
                .toList();
    }

    @Override
    @Transactional
    public AccountResponse create(CreateAccountRequest request) {
        if (accountRepository.existsById(request.accountId())) {
            throw new ConflictException("Account already exists: " + request.accountId());
        }
        try {
            var saved = accountRepository.saveAndFlush(AccountEntity.open(
                    request.accountId(),
                    request.accountType(),
                    request.currency(),
                    request.postedBalance()));
            return AccountResponseMapper.toResponse(saved);
        } catch (DataIntegrityViolationException e) {
            // Конкурентное создание того же accountId: уникальность обеспечивает первичный ключ.
            throw new ConflictException("Account already exists: " + request.accountId());
        }
    }
}
