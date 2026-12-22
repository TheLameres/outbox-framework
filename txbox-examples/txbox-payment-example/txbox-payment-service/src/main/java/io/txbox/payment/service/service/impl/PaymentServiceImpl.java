package io.txbox.payment.service.service.impl;

import com.somecompany.payment.domain.PaymentStatus;
import com.somecompany.payment.event.PaymentEvents;
import io.txbox.payment.service.domain.PaymentEntity;
import io.txbox.payment.service.domain.PaymentStatusHistoryEntity;
import io.txbox.payment.service.repository.AccountRepository;
import io.txbox.payment.service.repository.PaymentRepository;
import io.txbox.payment.service.service.ConflictException;
import io.txbox.payment.service.service.PaymentService;
import io.txbox.payment.api.CreatePaymentRequest;
import io.txbox.payment.api.PaymentResponse;
import io.txbox.payment.service.web.mapper.PaymentResponseMapper;
import io.txbox.producer.starter.template.OutboxTemplate;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Sort;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Instant;
import java.util.HexFormat;
import java.util.List;
import java.util.NoSuchElementException;
import java.util.UUID;

@Service
@RequiredArgsConstructor
public class PaymentServiceImpl implements PaymentService {

    private final PaymentRepository paymentRepository;
    private final AccountRepository accountRepository;
    private final OutboxTemplate outboxTemplate;

    @Override
    @Transactional
    public PaymentResponse create(String idempotencyKey, CreatePaymentRequest request) {
        if (idempotencyKey == null || idempotencyKey.isBlank() || idempotencyKey.length() > 128) {
            throw new IllegalArgumentException("Idempotency-Key must be 1..128 non-blank characters");
        }
        var clientId = request.clientId().trim();
        var accountId = request.sourceAccountId().trim();
        var amount = request.amount().setScale(2, RoundingMode.UNNECESSARY);
        var hash = requestHash(clientId, accountId, amount.toPlainString(), request.currency(),
                request.recipientReference());

        var payment = loadOrCreate(clientId, idempotencyKey, hash, accountId, request, amount);

        if (!payment.getRequestHash().equals(hash)) {
            throw new ConflictException(
                    "Idempotency-Key '%s' was already used with a different request".formatted(idempotencyKey));
        }
        if (payment.getStatus() != PaymentStatus.CREATED) {
            return PaymentResponseMapper.toResponse(payment);
        }

        var account = accountRepository.findById(accountId)
                .orElseThrow(() -> new NoSuchElementException("Account not found: " + accountId));
        if (!account.getCurrency().equals(payment.getCurrency())) {
            throw new IllegalArgumentException("Account currency does not match payment currency");
        }

        var now = Instant.now();
        if (accountRepository.tryReserve(accountId, amount, now) == 0) {
            payment.reject("INSUFFICIENT_FUNDS");
            return PaymentResponseMapper.toResponse(payment);
        }

        payment.reserve();
        outboxTemplate.publish(
                new PaymentEvents.ExecutionRequested(payment.getId(), amount, payment.getCurrency(), now),
                PaymentEvents.AGGREGATE_TYPE,
                payment.getId().toString());
        return PaymentResponseMapper.toResponse(payment);
    }

    private PaymentEntity loadOrCreate(String clientId, String idempotencyKey, String hash, String accountId,
                                       CreatePaymentRequest request, BigDecimal amount) {
        var payment = PaymentEntity.create(clientId, idempotencyKey, hash, accountId,
                request.recipientReference(), amount, request.currency());
        // criteria-insert обходит @GeneratedValue и аудитинг-листенеры: PK и timestamps готовит сервис, не фабрика.
        payment.setId(UUID.randomUUID());
        var now = Instant.now();
        payment.setCreatedAt(now);
        payment.setUpdatedAt(now);

        if (paymentRepository.saveOnConflictDoNothing(payment, "uk_payment_client_idempotency") == 0) {
            // uk_payment_client_idempotency: повтор с тем же Idempotency-Key возвращает исходный платёж.
            return paymentRepository.findByClientIdAndIdempotencyKey(clientId, idempotencyKey)
                    .orElseThrow(() -> new IllegalStateException("Inserted payment not found"));
        }
        // Строку payment вставил criteria-запрос (не persist): каскад history не сработает сам —
        // загружаем managed-копию и добавляем начальную запись истории, как раньше (from=null, to=CREATED).
        var created = paymentRepository.findById(payment.getId())
                .orElseThrow(() -> new IllegalStateException("Inserted payment not found"));
        created.getHistory().add(PaymentStatusHistoryEntity.of(null, PaymentStatus.CREATED, null));
        return created;
    }

    @Override
    @Transactional(readOnly = true)
    public List<PaymentResponse> list() {
        return paymentRepository.findAll(Sort.by("createdAt").ascending()).stream()
                .map(PaymentResponseMapper::toResponse)
                .toList();
    }

    @Override
    @Transactional(readOnly = true)
    public PaymentResponse get(UUID id) {
        return paymentRepository.findById(id)
                .map(PaymentResponseMapper::toResponse)
                .orElseThrow(() -> new NoSuchElementException("Payment not found: " + id));
    }

    private static String requestHash(String clientId, String accountId, String amount,
                                      String currency, String recipientReference) {
        var canonical = "%s|%s|%s|%s|%s".formatted(clientId, accountId, amount, currency, recipientReference);
        try {
            var digest = MessageDigest.getInstance("SHA-256")
                    .digest(canonical.getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(digest);
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 is not available", e);
        }
    }
}
