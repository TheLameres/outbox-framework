package io.txbox.payment.service.service.impl;

import com.somecompany.payment.domain.PaymentStatus;
import io.txbox.payment.service.domain.PaymentEntity;
import io.txbox.payment.service.repository.AccountRepository;
import io.txbox.payment.service.repository.PaymentRepository;
import io.txbox.payment.service.service.LedgerService;
import io.txbox.payment.service.service.PaymentSettlementService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.util.NoSuchElementException;
import java.util.UUID;

/**
 * {@code noRollbackFor = IllegalStateException.class} безопасен: все проверки
 * IllegalStateException (конфликт терминалов, verifyMoney, счета, requireReserved)
 * выполняются до изменений денег, ledger и history — внешняя TX listener'а коммитит markFailed.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class PaymentSettlementServiceImpl implements PaymentSettlementService {

    private final PaymentRepository paymentRepository;
    private final AccountRepository accountRepository;
    private final LedgerService ledgerService;

    @Override
    @Transactional
    public void onAccepted(UUID paymentId, UUID providerPaymentId) {
        var payment = lockPayment(paymentId);
        if (payment.getStatus().isTerminal() || payment.getStatus() == PaymentStatus.PROCESSING) {
            log.info("Late/duplicate accepted ignored: paymentId={}, status={}", paymentId, payment.getStatus());
            return;
        }
        payment.markProcessing(providerPaymentId);
    }

    @Override
    @Transactional(noRollbackFor = IllegalStateException.class)
    public void onSucceeded(UUID paymentId, BigDecimal amount, String currency) {
        var payment = lockPayment(paymentId);
        // Конфликт терминалов проверяется ДО любых изменений денег и истории:
        // IllegalStateException классифицируется TxBox как Fatal -> inbox FAILED.
        if (payment.getStatus() == PaymentStatus.REJECTED) {
            throw new IllegalStateException("Conflicting succeeded for REJECTED payment " + paymentId);
        }
        verifyMoney(payment, amount, currency);
        if (payment.getStatus() == PaymentStatus.COMPLETED) {
            log.info("Duplicate succeeded ignored: paymentId={}", paymentId);
            return;
        }

        var source = accountRepository.findWithLockById(payment.getSourceAccountId())
                .orElseThrow(() -> new IllegalStateException("Source account not found: " + payment.getSourceAccountId()));
        ledgerService.recordSettlement(payment, source);
        payment.complete();
    }

    @Override
    @Transactional(noRollbackFor = IllegalStateException.class)
    public void onRejected(UUID paymentId, BigDecimal amount, String currency, String reason) {
        var payment = lockPayment(paymentId);
        if (payment.getStatus() == PaymentStatus.COMPLETED) {
            throw new IllegalStateException("Conflicting rejected after COMPLETED payment " + paymentId);
        }
        verifyMoney(payment, amount, currency);
        if (payment.getStatus() == PaymentStatus.REJECTED) {
            log.info("Duplicate rejected ignored: paymentId={}", paymentId);
            return;
        }

        var source = accountRepository.findWithLockById(payment.getSourceAccountId())
                .orElseThrow(() -> new IllegalStateException("Source account not found: " + payment.getSourceAccountId()));
        source.release(amount);
        payment.reject(reason);
    }

    private PaymentEntity lockPayment(UUID paymentId) {
        return paymentRepository.findWithLockById(paymentId)
                .orElseThrow(() -> new NoSuchElementException("Payment not found: " + paymentId));
    }

    private static void verifyMoney(PaymentEntity payment, BigDecimal amount, String currency) {
        if (payment.getAmount().compareTo(amount) != 0 || !payment.getCurrency().equals(currency)) {
            throw new IllegalStateException(
                    "Money mismatch for payment %s: expected %s %s, got %s %s".formatted(
                            payment.getId(), payment.getAmount(), payment.getCurrency(), amount, currency));
        }
    }
}
