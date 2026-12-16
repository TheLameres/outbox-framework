package io.txbox.payment.service.repository;

import io.txbox.payment.service.domain.PaymentEntity;

/**
 * Вставляет payment с ON CONFLICT DO NOTHING по uk_payment_client_idempotency.
 *
 * <p>Предусловие: {@code id}, {@code createdAt}, {@code updatedAt} у сущности заполнены вызывающим —
 * criteria-insert обходит {@code @GeneratedValue} и аудитинг-листенеры.
 *
 * @return 1 — вставлено; 0 — конфликт: платёж с тем же (client_id, idempotency_key) уже есть.
 */
public interface PaymentRepositoryCustom {

    int saveOnConflictDoNothing(PaymentEntity entity);
}
