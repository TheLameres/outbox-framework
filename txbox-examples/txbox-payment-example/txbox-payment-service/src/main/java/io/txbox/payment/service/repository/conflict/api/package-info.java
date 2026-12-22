/**
 * Подсистема criteria-insert + ON CONFLICT: идемпотентные вставки через criteria
 * {@code INSERT ... ON CONFLICT} (PostgreSQL) в обход {@code @GeneratedValue} и аудитинг-листенеров —
 * {@code id}, {@code createdAt}, {@code updatedAt} заполняются до вставки.
 *
 * <p>Подключаемый fragment-контракт ({@code CriteriaInsertOnConflict}: {@code saveOnConflict} с лямбдой
 * через {@link OnConflictBuilder}, готовый {@code saveOnConflictDoNothing(entity, constraintName)};
 * возврат 1 — вставлено, 0 — конфликт) живёт в фасадном корне {@code conflict/}, родительском пакете.
 *
 * <p>{@link EntityIdentifierGenerator} заполняет id до вставки, {@link EntityLifecycleExecutor} прогоняет
 * prePersist-подготовку — заполняет только отсутствующие значения, установленные вызывающим не затирает.
 * DSL-типы: {@link OnConflict}, {@link OnConflictBuilder},
 * {@link OnConflictUpdateBuilder} ({@code set(SingularAttribute, OnConflictValue)}),
 * {@link OnConflictValues} ({@code excluded()} / {@code value(...)}), {@link ExcludedValue}, {@link LiteralValue}.
 */
package io.txbox.payment.service.repository.conflict.api;
