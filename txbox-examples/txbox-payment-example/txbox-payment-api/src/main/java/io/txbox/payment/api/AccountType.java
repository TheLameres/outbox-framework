package io.txbox.payment.api;

/**
 * Тип счёта payment-service; часть контракта {@code POST /api/accounts}
 * и элемента {@code accountType} ответа {@link AccountResponse}.
 */
public enum AccountType {
    CUSTOMER,
    CLEARING
}
