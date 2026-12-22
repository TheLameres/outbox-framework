/**
 * Фасад подсистемы criteria-insert + ON CONFLICT: fragment-интерфейс {@link CriteriaInsertOnConflict},
 * подключаемый к Spring Data-репозиторию ({@code PaymentRepository extends ..., CriteriaInsertOnConflict<PaymentEntity>}),
 * и его реализация {@code CriteriaInsertOnConflictImpl} — рядом, в этом же пакете: discovery Spring Data
 * ищет реализацию {@code <Фрагмент>Impl} в пакете самого fragment-интерфейса.
 *
 * <p>Контракт: {@link CriteriaInsertOnConflict#saveOnConflict} — вставка с действием ON CONFLICT,
 * собранным лямбдой через {@code OnConflictBuilder}; {@link CriteriaInsertOnConflict#saveOnConflictDoNothing} —
 * готовый {@code ON CONFLICT ... DO NOTHING} по имени констрейнта. Возврат: 1 — строка вставлена или (при DO UPDATE)
 * обновлена по конфликту, 0 — вставка отклонена (DO NOTHING). Состав подсистемы: {@code api} — DSL-контракт, {@code impl} — реализации DSL
 * и точка сборки, {@code impl/hibernate} — Hibernate-исполнение.
 */
package io.txbox.payment.service.repository.conflict;
