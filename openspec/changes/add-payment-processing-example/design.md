# Design

## Context

`txbox-full-example` показывает механизм outbox/inbox на заказе, а `txbox-coffeeshop-example` — распределённую хореографию без финансового журнала и сверок. Новый пример должен оставаться небольшим, но содержать сквозной денежный сценарий. Используются существующие `OutboxTemplate`, inbox annotations и Kafka-стартеры без правок фреймворка.

Обязательные инварианты репозитория:

- бизнес-изменение и `OutboxTemplate.publish()` находятся в одной локальной транзакции;
- методы `@InboxEventHandler` не имеют `@Transactional`: транзакцию уже открыл TxBox listener;
- каждое событие имеет явный уникальный `eventType`;
- Kafka key = `aggregateId` = `paymentId` для всех событий этого платежа;
- публикация в брокер не выполняется внутри бизнес-транзакции вручную: этим управляет существующий `OutboxPoller`.

## Goals / Non-Goals

**Goals:**

- Показать разницу между транспортной идемпотентностью inbox и бизнес-идемпотентностью платежа.
- Доказать невозможность двойного резерва, списания или освобождения средств при повторах и конкуренции.
- Показать, что отсутствие ответа и окончательный отказ — разные состояния.
- Связать `COMPLETED` со сбалансированными проводками, а не только со сменой строки статуса.
- Восстановить потерянный ответ через сверку, не создавая второй платёж или вторые проводки.

**Non-Goals:**

- Не моделировать полный банковский учёт и все типы платежей.
- Не вводить общий payment framework, state machine library или отдельный ledger-сервис.
- Не обещать глобальный порядок событий разных платежей или exactly-once side effects.
- Не добавлять production security, deployment и observability сверх текущих демонстрационных возможностей.

## Architecture

```text
Client
  │ POST /api/payments + Idempotency-Key
  ▼
payment-service ── PostgreSQL: payment / account / ledger / reconciliation
  │ outbox: payment.execution-requested
  ▼
Kafka payment.events, key=paymentId
  ▼
provider-simulator ── PostgreSQL: provider_payment / statement projection
  │ outbox: provider.payment-accepted
  │ manual REST: succeed / reject
  │ outbox: provider.payment-succeeded / rejected
  ▼
payment-service inbox
  ├─ accepted → PROCESSING
  ├─ succeeded → списание резерва + ledger + COMPLETED
  └─ rejected → освобождение резерва + REJECTED

payment-service reconciliation
  │ REST GET /api/provider/statements/current
  ▼
provider-simulator statement
```

## Decisions

### D1. Три Maven-модуля и два независимых хранилища

Структура:

```text
txbox-payment-example/
├── pom.xml
├── txbox-payment-domain/
├── txbox-payment-service/
├── txbox-payment-provider-simulator/
├── docker-compose.yml
├── docker/
└── README.md
```

Domain-модуль содержит только event records, перечисления внешних статусов и Jackson-контрактные тесты. JPA-сущности и бизнес-логика остаются в приложениях. Каждое приложение подключает оба Kafka-стартара, потому что принимает и публикует события.

Альтернатива с одним приложением отклонена: она не показывает независимые локальные транзакции и потерю ответа между системами. Три бизнес-сервиса с отдельным ledger также избыточны: проводки принадлежат локальной транзакции payment-service.

### D2. Статусы отражают только наблюдаемые факты

Граф:

```text
CREATED → RESERVED → PROCESSING → COMPLETED
    │          │            └────→ REJECTED
    │          ├─────────────────→ COMPLETED
    │          └─────────────────→ REJECTED
    └────────────────────────────→ REJECTED
```

`SENT` не добавляется: у бизнес-кода нет подтверждённого callback от `OutboxPoller` о публикации конкретного сообщения. `RESERVED` означает, что команда надёжно записана в outbox; `PROCESSING` — что получен ответ провайдера. Финальное событие может прийти без наблюдавшегося accepted и сократить путь `RESERVED → COMPLETED/REJECTED`.

`COMPLETED` и `REJECTED` терминальны. Повтор того же итогового события — no-op. Поздний accepted после терминала — no-op. Конфликтующий итог не меняет деньги и статус, а регистрируется как ошибка обработки для последующего разбора. Тайм-аут ожидания не переводит платёж в `REJECTED`: активный платёж остаётся доступным опросу и сверке.

### D3. Создание платежа и резерв атомарны

`POST /api/payments` принимает `clientId`, `sourceAccountId`, `amount`, `currency`, `recipientReference` и HTTP `Idempotency-Key`. Версия примера поддерживает только положительный `BigDecimal` и RUB с масштабом 2.

В одной транзакции:

1. Выполнить `INSERT ... ON CONFLICT (client_id, idempotency_key) DO NOTHING`.
2. Прочитать платёж под `PESSIMISTIC_WRITE` по бизнес-ключу.
3. Сравнить `request_hash`: другой payload с тем же ключом даёт HTTP 409.
4. Если платёж уже обработан этим запросом, вернуть текущее представление без нового резерва и события.
5. Выполнить один условный `UPDATE account ... WHERE posted_balance - reserved_balance >= amount`.
6. При нулевом update сохранить `REJECTED/INSUFFICIENT_FUNDS` без outbox-события.
7. Иначе сохранить `RESERVED`, history и `payment.execution-requested` через outbox.

Уникальный индекс защищает от параллельных одинаковых API-запросов; атомарный account update — от перерасхода разными платежами. Проверка `SELECT` с последующим `UPDATE` без блокировки не используется.

### D4. Provider-simulator имеет ручной окончательный результат

По `payment.execution-requested` провайдер блокирует/создаёт запись с уникальным `paymentId`. Повтор команды с новым `messageId` не создаёт вторую provider-операцию и не публикует повторный accepted.

Первичная обработка создаёт `providerPaymentId`, статус `ACCEPTED` и `provider.payment-accepted` в одной TX. REST-действия:

- `POST /api/provider/payments/{paymentId}/succeed`;
- `POST /api/provider/payments/{paymentId}/reject` с причиной.

Оба действия блокируют provider-строку, разрешают только `ACCEPTED → SUCCEEDED/REJECTED`, сохраняют итог и публикуют событие атомарно. Повтор того же действия — no-op; попытка изменить противоположный терминал — HTTP 409.

### D5. Финализация и двойная запись находятся в одной TX

Payment-service получает платёж под `PESSIMISTIC_WRITE`. При успехе:

1. Проверить, не является ли платёж уже `COMPLETED`.
2. Проверить сумму и валюту события против сохранённого платежа.
3. Уменьшить у клиента `posted_balance` и `reserved_balance` на сумму.
4. Увеличить учётный остаток `PROVIDER_CLEARING`.
5. Создать ledger transaction с `Dr CUSTOMER` и `Cr PROVIDER_CLEARING` на одинаковую сумму.
6. Перевести платёж в `COMPLETED`, сохранить history.

Уникальный `ledger_transaction.payment_id` — вторая граница от повторных проводок, но не заменяет проверку состояния. LedgerService до записи проверяет равенство debit и credit по каждой валюте. Резерв сам по себе ledger-проводок не создаёт.

При отказе уменьшается только `reserved_balance`, платёж становится `REJECTED`, ledger transaction отсутствует. Повторный отказ не меняет остаток. Возврат после `COMPLETED` в этой версии не реализуется и не имитируется сменой статуса.

### D6. Повтор сообщения и повтор бизнес-операции различаются

TxBox inbox пропускает повторный `messageId`, но одинаковое доменное событие может быть опубликовано заново с новым `messageId`. Поэтому каждый обработчик повторно проверяет агрегат под блокировкой.

Все события одного `paymentId` имеют одинаковый Kafka key независимо от `aggregateType` (`Payment` или `ProviderPayment`). Это сохраняет порядок записей одного производителя по платежу, но не отменяет guards: ранние и поздние события могут возникнуть при восстановлении, ручной инъекции и разных producer-процессах.

### D7. Сверка сначала фиксирует факты, затем исправляет однозначные случаи

Provider endpoint возвращает statement с `statementId` и строками `paymentId`, `providerPaymentId`, `amount`, `currency`, `status`, `processedAt`. Payment-service получает выписку HTTP-запросом вне транзакции записи результата.

Для каждого запуска сохраняются `reconciliation_run`, сырые `statement_line` и `reconciliation_break`. Уникальность строки — `(statement_id, provider_payment_id)`. Сопоставление выполняется сначала по `paymentId`, затем по `providerPaymentId`; сумма и дата не используются как самостоятельный надёжный ключ.

Правила:

- `MISSING_INTERNAL`: строка провайдера не найдена внутри;
- `MISSING_EXTERNAL`: внутренний активный платёж старше grace period отсутствует в выписке;
- `AMOUNT_MISMATCH`, `STATUS_MISMATCH`: найденные записи различаются;
- `DUPLICATE`: более одного внутреннего или внешнего кандидата;
- `MATCHED`: идентификаторы, сумма, валюта и семантический статус совпали.

Автоматическое восстановление вызывает те же сервисные методы, что inbox:

- statement `ACCEPTED` + внутренний `RESERVED` → `PROCESSING`;
- statement `SUCCEEDED` + активный платёж + совпавшие деньги → стандартное завершение;
- statement `REJECTED` + активный платёж + совпавшие деньги → стандартный отказ.

Каждое исправление выполняется в отдельной короткой TX. Конфликт терминалов, `MISSING_*`, `DUPLICATE` и денежные расхождения остаются break без автоматического изменения. Отсутствие в одной выписке никогда не считает платёж отклонённым.

### D8. Минимальные REST-контракты и схема

Payment-service, порт `8084`:

- `POST /api/payments`, `GET /api/payments`, `GET /api/payments/{id}`;
- `GET /api/accounts`;
- `POST /api/reconciliations/run`, `GET /api/reconciliations/{id}`.

Provider-simulator, порт `8085`:

- `GET /api/provider/payments`;
- `POST /api/provider/payments/{paymentId}/succeed`;
- `POST /api/provider/payments/{paymentId}/reject`;
- `GET /api/provider/statements/current`.

Payment БД: `payment`, `payment_status_history`, `account`, `ledger_transaction`, `ledger_entry`, `reconciliation_run`, `statement_line`, `reconciliation_break` плюс существующие TxBox outbox/inbox. Provider БД: `provider_payment` плюс TxBox outbox/inbox. Liquibase создаёт тестовые RUB-счета клиента и clearing; `ddl-auto=validate`.

Ошибки REST используют `ProblemDetail`: 400 для входа, 404 для отсутствия, 409 для конфликта идемпотентности или статуса. Суммы не сериализуются через `double`.

### D9. Проверки и воспроизводимость

Автоматические тесты:

- доменные переходы и JSON/registry всех событий;
- одинаковые и конфликтующие idempotency requests;
- два параллельных платежа при остатке, достаточном только одному;
- happy path и reject через реальные PostgreSQL/Kafka Testcontainers;
- повторные accepted/succeeded/rejected с новыми messageId;
- финальное событие до accepted и поздний accepted после терминала;
- ровно одна ledger transaction и сбалансированные entries;
- сверка всех break types и восстановление потерянного succeeded;
- запрет автоотказа по `MISSING_EXTERNAL`.

Compose содержит Kafka KRaft, PostgreSQL 17 с init двух баз и оба приложения. README даёт последовательный happy path, reject, duplicate request, повтор provider action и потерянный ответ с последующей сверкой. Runtime-сценарии, не выполненные автоматически, явно помечаются как ручная приёмка.

## Risks / Trade-offs

- Ручной provider-simulator не моделирует реальную сеть; это осознанный способ воспроизводить терминальные состояния без внешних зависимостей.
- RUB-only и отсутствие reversal ограничивают бухгалтерскую полноту, но позволяют сосредоточиться на идемпотентности и сверке.
- Пессимистические блокировки увеличивают ожидание, однако транзакции короткие и порядок блокировок фиксирован.
- Автовосстановление из выписки допускается только при совпадении всех бизнес-ключей; остальные случаи требуют разбора.
- Демо использует открытые REST endpoints и demo credentials; публичное развёртывание не предполагается.

## Migration / Rollout

Это добавление нового примера без миграции существующих данных. Сначала добавляются reactor и domain, затем приложения и тесты, после этого Compose и документация. Существующие volumes и примеры не используются. Откат состоит в удалении нового модуля, его module-записи и разделов документации; изменений схемы существующих приложений нет.
