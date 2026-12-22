/**
 * Внутренние реализации DSL из {@link io.txbox.payment.service.repository.conflict.api}:
 * билдеры {@code DefaultOnConflictAssignment}, {@code DefaultOnConflictBuilder},
 * {@code DefaultOnConflictUpdateBuilder} и записи-действия {@code DoNothingOnConflictAction} /
 * {@code DoUpdateOnConflictAction} — данные для Hibernate-исполнителя.
 *
 * <p>Точка сборки — {@code OnConflictBuilderFactory} и его Spring-конфигурация
 * {@code OnConflictConfiguration}. Пакет внутренний: наружу торчит только api.
 */
package io.txbox.payment.service.repository.conflict.impl;
