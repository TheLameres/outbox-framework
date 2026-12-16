package io.txbox.payment.service.service;

import io.txbox.payment.service.domain.EntryDirection;
import io.txbox.payment.service.domain.LedgerEntryEntity;
import io.txbox.payment.service.domain.LedgerTransactionEntity;
import io.txbox.payment.service.repository.AccountRepository;
import io.txbox.payment.service.repository.LedgerTransactionRepository;
import io.txbox.payment.service.service.impl.LedgerServiceImpl;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;

class LedgerServiceTest {

    private final LedgerServiceImpl ledgerService = new LedgerServiceImpl(
            mock(LedgerTransactionRepository.class), mock(AccountRepository.class));

    @Test
    void unbalancedOperation_isRejected() {
        var transaction = LedgerTransactionEntity.of(
                UUID.randomUUID(), new BigDecimal("100.00"), "RUB",
                LedgerEntryEntity.of("acc-client-1", EntryDirection.DEBIT, new BigDecimal("100.00"), "RUB"),
                LedgerEntryEntity.of(LedgerService.CLEARING_ACCOUNT_ID, EntryDirection.CREDIT,
                        new BigDecimal("90.00"), "RUB"));

        assertThatThrownBy(() -> ledgerService.verifyBalanced(transaction))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("Unbalanced ledger transaction");
    }
}
