package io.txbox.payment.api;

/**
 * Классификация строки выписки при сверке; часть контракта
 * {@code GET /api/reconciliations} и статусов сверки.
 */
public enum ReconciliationStatus {
    MATCHED,
    MISSING_INTERNAL,
    MISSING_EXTERNAL,
    AMOUNT_MISMATCH,
    STATUS_MISMATCH,
    DUPLICATE
}
