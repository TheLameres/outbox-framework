/**
 * Hibernate-специфика подсистемы conflict: работа через {@code Session} и JPA criteria-типы Hibernate —
 * {@code JpaCriteriaInsertValues}, {@code JpaConflictClause} / {@code JpaConflictUpdateAction} для
 * разворачивания действия ON CONFLICT.
 *
 * <p>{@code HibernateOnConflictExecutor} разворачивает действие ON CONFLICT в criteria-конфликт-клаузу;
 * {@code HibernateEntityIdentifierGenerator} и {@code HibernateEntityLifecycleExecutor} — реализации
 * генератора id и prePersist-подготовки ({@code EntityIdentifierGenerator} / {@code EntityLifecycleExecutor}
 * из api) поверх Hibernate.
 */
package io.txbox.payment.service.repository.conflict.impl.hibernate;
