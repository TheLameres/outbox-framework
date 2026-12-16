package io.txbox.payment.service.service.impl;

import io.txbox.payment.service.domain.AccountEntity;
import io.txbox.payment.service.domain.EntryDirection;
import io.txbox.payment.service.domain.LedgerEntryEntity;
import io.txbox.payment.service.domain.LedgerTransactionEntity;
import io.txbox.payment.service.domain.PaymentEntity;
import io.txbox.payment.service.repository.AccountRepository;
import io.txbox.payment.service.repository.LedgerTransactionRepository;
import io.txbox.payment.service.service.LedgerService;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.util.EnumMap;

@Service
@RequiredArgsConstructor
public class LedgerServiceImpl implements LedgerService {

    private final LedgerTransactionRepository ledgerRepository;
    private final AccountRepository accountRepository;

    @Override
    public void recordSettlement(PaymentEntity payment, AccountEntity sourceAccount) {
        if (ledgerRepository.existsByPaymentId(payment.getId())) {
            throw new IllegalStateException("Ledger transaction already exists for payment " + payment.getId());
        }
        var clearing = accountRepository.findWithLockById(LedgerService.CLEARING_ACCOUNT_ID)
                .orElseThrow(() -> new IllegalStateException("Clearing account not found"));

        var amount = payment.getAmount();
        var currency = payment.getCurrency();
        var transaction = LedgerTransactionEntity.of(
                payment.getId(), amount, currency,
                LedgerEntryEntity.of(sourceAccount.getId(), EntryDirection.DEBIT, amount, currency),
                LedgerEntryEntity.of(clearing.getId(), EntryDirection.CREDIT, amount, currency));

        verifyBalanced(transaction);
        sourceAccount.settle(amount);
        clearing.credit(amount);
        ledgerRepository.save(transaction);
    }

    @Override
    public void verifyBalanced(LedgerTransactionEntity transaction) {
        var totals = new EnumMap<EntryDirection, BigDecimal>(EntryDirection.class);
        transaction.getEntries().stream()
                .filter(e -> e.getAmount().signum() > 0)
                .forEach(e -> {
                    if (!transaction.getCurrency().equals(e.getCurrency())) {
                        throw new IllegalArgumentException("Entry currency mismatch");
                    }
                    totals.merge(e.getDirection(), e.getAmount(), BigDecimal::add);
                });

        var debit = totals.getOrDefault(EntryDirection.DEBIT, BigDecimal.ZERO);
        var credit = totals.getOrDefault(EntryDirection.CREDIT, BigDecimal.ZERO);
        if (transaction.getEntries().size() < 2 || debit.compareTo(credit) != 0) {
            throw new IllegalArgumentException(
                    "Unbalanced ledger transaction: debit=%s, credit=%s".formatted(debit, credit));
        }
    }
}
