# Tasks

Примечание для кодера: Java-код писать по skill `java-25-guideline-thelameres` (var, Stream API); механику и точные сигнатуры брать из design D1–D2, тест — по образцу `PaymentRepositoryCustomImplTest`.

> **Шаг 2 (группа 2) в этой итерации НЕ выполняется** — задача зафиксирована на будущее, выполняется отдельным заданием после приёмки шага 1.

## 1. Обобщённый механизм (шаг 1)

- [x] 1.1 Создать `txbox-examples/txbox-payment-example/txbox-payment-service/src/main/java/io/txbox/payment/service/repository/CriteriaInsertOnConflict.java`: `final`-класс с приватным конструктором и статическим методом `<T> int saveOnConflictDoNothing(Session session, T entity, String constraintName)` по design D1–D2 — метамодель `session.getMetamodel().entity(...)`, `getSingularAttributes()` → единый список, пути `target.get(attr)` (перегрузка `setInsertionTargetPaths(Path<?>...)`), значения `criteriaBuilder.value(...)` через property access — геттер по конвенции (`get` + имя атрибута с заглавной) через `entityClass.getMethod(...)` + `invoke` (либо `getJavaMember()` как `Method`, если метамодель даёт property access), конфликт-клауза `conflictOnConstraint(constraintName).onConflictDoNothing()`, исполнение `session.createMutationQuery(...).executeUpdate()`; javadoc-предусловие: `id`/`createdAt`/`updatedAt` заполняет вызывающий (criteria-insert обходит `@GeneratedValue` и аудитинг-листенеры). Проверка: `mvn -pl txbox-examples/txbox-payment-example/txbox-payment-service -am compile` зелёный.
- [x] 1.2 Добавить тест `CriteriaInsertOnConflictTest` (тот же пакет в `src/test/java`) по design D4: аннотации и properties — копия `PaymentRepositoryCustomImplTest`, `@Transactional @Rollback`, `EntityManager` → `unwrap(Session.class)`, сущность через `PaymentEntity.create(...)` + `setId/setCreatedAt/setUpdatedAt`, сид аккаунта через `JdbcTemplate`; ассерты: первая вставка `isNotZero()`, повтор с той же сущностью `isZero()`, строка в БД — `status` из сущности, `rejection_reason` и `provider_payment_id` = `NULL`, `created_at` близко к заданному (в пределах 1 мс). Проверка: `mvn -pl txbox-examples/txbox-payment-example/txbox-payment-service -am test` зелёный (нужен Docker; тест покрывает null-ветку значений — при отказе Hibernate от untyped null применить fallback из design D2: `nullLiteral(attribute.getJavaType())`, далее — пропуск null-атрибутов).
- [x] 1.3 Финальная проверка шага 1: полный прогон модуля с тестами зелёный; `git status` — только новый класс, новый тест и openspec-артефакты; `PaymentRepositoryCustomImpl` не изменён.

## 2. Переключение репозитория на механизм (шаг 2 — НЕ выполняется в этой итерации)

- [ ] 2.1 Переключить `PaymentRepositoryCustomImpl.saveOnConflictDoNothing` на `CriteriaInsertOnConflict.saveOnConflictDoNothing(session, paymentEntity, "uk_payment_client_idempotency")`: удалить локальные `getTargetPath`/`getValues`, импорт `PaymentEntity_` и хардкод `PaymentStatus.CREATED`; javadoc-предусловие оставить на `PaymentRepositoryCustom`. Проверка: существующий `PaymentRepositoryCustomImplTest` зелёный без правок.
- [ ] 2.2 Прогон модуля с тестами: `mvn -pl txbox-examples/txbox-payment-example/txbox-payment-service -am test` зелёный; `git diff` — изменения только в `PaymentRepositoryCustomImpl` (и openspec); новой логики сверх делегирования нет.

## Workflow follow-up

- Ревью шага 1 (валидатор, `java-code-review` — по регламенту проекта); после приёмки — выполнить шаг 2 отдельным заданием.
- Архивировать change после ревью обеих групп и синхронизировать спеку `payment-service-repository` в main specs.
