# Proposal

## Why

Механизм criteria-insert `ON CONFLICT DO NOTHING` захардкожен в приватных методах `PaymentRepositoryCustomImpl` (`getTargetPath`/`getValues` под конкретно `PaymentEntity`, хардкод `PaymentStatus.CREATED`, javadoc-предусловие о заполнении `id`/дат размазано по репозиторию). Обобщить его в отдельный переиспользуемый вход нужно до шага 2 — переключения репозитория на механизм, — и тем же механизмом смогут пользоваться будущие сущности примера платежа без копирования 11-строчных списков колонок и значений. Механизм остаётся локальным для примера: в `txbox-jpa` он не выносится.

## What Changes

- Новый класс `CriteriaInsertOnConflict` в пакете `io.txbox.payment.service.repository` (модуль `txbox-payment-service`) — статический обобщённый метод `<T> int saveOnConflictDoNothing(Session session, T entity, String constraintName)`.
- Инференс цели вставки по runtime JPA-метамодели: `createCriteriaInsertValues(entity.getClass())`, целевые пути — все singular-атрибуты сущности (включая `id`, `createdAt`, `updatedAt`; коллекции-ассоциации исключаются самой метамоделью), значения читаются из переданной сущности (в т.ч. enum `status` — без хардкода; null-поля — как null).
- javadoc-предусловие переносится в метод: `id`, `createdAt`, `updatedAt` заполняет вызывающий — criteria-insert обходит `@GeneratedValue` и аудитинг-листенеры.
- Testcontainers-тест механизма по образцу `PaymentRepositoryCustomImplTest`: вставка `PaymentEntity` через новый механизм → не ноль; повтор с тем же `(client_id, idempotency_key)` → 0.
- Шаг 2 — отдельная задача в этом же change, сейчас НЕ выполняется: переключить `PaymentRepositoryCustomImpl.saveOnConflictDoNothing` на обобщённый механизм (удалить локальные `getTargetPath`/`getValues`, передавать `uk_payment_client_idempotency`), сохранив существующий тест зелёным.
- Поведение payment-service (REST, сага, идемпотентная логика) не меняется; в шаге 1 `PaymentRepositoryCustomImpl` не трогается.

## Capabilities

### New Capabilities

- `payment-service-repository`: поведение слоя доступа к данным примера платежа — идемпотентная вставка сущности criteria-insert с `ON CONFLICT DO NOTHING` по именованному constraint (семантика результата 1/0, источник значений — сущность, предусловие заполнения генерируемых полей вызывающим).

### Modified Capabilities

Нет. Спека `payment-service-api` и прочие спецификации не меняются: наблюдаемое поведение payment-service идентично.

## Impact

- Модуль `txbox-examples/txbox-payment-example/txbox-payment-service`: новый класс + новый тест; ни один существующий класс в шаге 1 не изменяется.
- Новых зависимостей нет: Hibernate ORM 7.4 (`org.hibernate.query.criteria.*`, runtime-метамодель через `Session.getMetamodel()`) и `jakarta.persistence-api` 3.2 уже в classpath.
- Шаг 2 (в рамках change, отдельно от шага 1): упрощение `PaymentRepositoryCustomImpl` — удаление локальных `getTargetPath`/`getValues` и использования статической метамодели `PaymentEntity_`; конфигурация аннотационного процессора метамодели не меняется.
- Модули фреймворка (`txbox-jpa`, стартеры) и другие примеры не затрагиваются.

## Out of Scope

- Перенос механизма в `txbox-jpa`/общие модули фреймворка — сознательно не делается, механизм остаётся в примере.
- Выполнение шага 2 в этой итерации: задача фиксируется в tasks.md как отдельный шаг, сейчас не выполняется.
- Изменение схемы БД, Liquibase, constraint'ов и таблицы `payment`.
- Обобщение update/upsert (`ON CONFLICT DO UPDATE`) и batch-вставок — только insert + DO NOTHING.
