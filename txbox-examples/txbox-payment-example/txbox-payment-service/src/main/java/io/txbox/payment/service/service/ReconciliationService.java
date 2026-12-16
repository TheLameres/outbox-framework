package io.txbox.payment.service.service;

import io.txbox.payment.api.ReconciliationRunResponse;
import io.txbox.payment.service.web.mapper.ReconciliationRunResponseMapper;

import java.util.UUID;

/**
 * Оркестрация сверки без общей длинной транзакции: HTTP-запрос выписки идёт вне TX,
 * снимок фиксируется отдельной TX, а каждое восстановление — через стандартные
 * методы {@link PaymentSettlementService} в собственной короткой TX.
 */
public interface ReconciliationService {

    ReconciliationRunResponse run();

    ReconciliationRunResponse get(UUID id);
}
