# Proposal

## Why

Значительная часть поведения TxBox (модель событий, поллер outbox, JPA-хранилище, Kafka-транспорт, автоконфигурация стартеров) реализована и покрыта инвариантами AGENTS.md, но не зафиксирована в OpenSpec-спеках. Спеками покрыты только RabbitMQ-транспорт, message-position, диспетчеризация inbox и упаковка consumer-модулей. Change фиксирует текущее наблюдаемое поведение (as-is) как спецификации, чтобы дальнейшие изменения валидировались против явного контракта, а не против чтения кода.

## What Changes

- Код проекта НЕ меняется — change создаёт только спецификации по факту реализации.
- Создаются пять новых спек, описывающих существующее поведение:
  - модель событий и wire-контракт заголовков `txbox-*` вместе с контрактами producer-api/consumer-api;
  - цикл публикации outbox (OutboxPoller: claim → publish вне транзакции → applyOutcomes, три транзакции);
  - JPA-хранилище outbox и общие JPA-абстракции (сущность, репозиторий, Liquibase-changelog, `@MappedSuperclass`);
  - Kafka-транспорт (продюсер и консьюмер: ключ партиции, транзакционный listen, дедупликация, ack-политика);
  - автоконфигурация Kafka-стартеров (регистрируемые бины, properties `txbox.producer.*` / `txbox.consumer.*`).
- Расхождения код↔AGENTS.md, найденные при чтении, фиксируются в отчёте, но НЕ зашиваются в спеки желаемым поведением (см. design.md, «Зафиксированные расхождения»).

### Вне скоупа

- Изменение любого кода, конфигурации и схем БД.
- Модули `txbox-examples` (демо-приложения не специфицируются).
- RabbitMQ-путь — уже покрыт спеками `rabbitmq-outbox`, `rabbitmq-inbox`.
- Диспетчеризация inbox (`inbox-event-dispatching`), позиции сообщений (`message-position`), упаковка consumer-модулей (`consumer-packaging`) — существующие спеки, новые спеки ссылаются на их границы и не повторяют их требования.

## Capabilities

### New Capabilities

- `event-model`: доменная модель сообщений (`Message`, `OutboxMessage`, `InboxMessage`, `MessageStatus`), аннотация `@DomainEvent` и реестр типов, транспорт-нейтральные заголовки `txbox-*`, контракты `OutboxPublisher`/`PublishOutcome` и `InboxStore`/`ProcessingOutcome`/`ProcessingOutcomeClassifier`, публичный API обработчиков (`@InboxEventListener`, `@InboxEventHandler`, `InboundEventContext`).
- `outbox-publishing`: цикл поллера outbox — захват пачки (`FOR UPDATE SKIP LOCKED` → `IN_FLIGHT`), параллельная публикация вне транзакции на виртуальных потоках, применение исходов (`PROCESSED` / возврат в `PENDING` / `FAILED` / `SKIPPED`), планировщик и обслуживание (purge, reclaimStale), `OutboxTemplate` как точка записи.
- `outbox-storage`: JPA-хранилище outbox — сущность `txbox_outbox_events`, репозиторий с нативным `claimBatch`, переходы статусов, Liquibase-changelog outbox, общие JPA-абстракции `AbstractMessageEntity` / `AbstractJpaMessageStore` / регистрация пакетов сущностей.
- `kafka-transport`: Kafka-продюсер (конвертер, ключ партиции = aggregateId, классификация ошибок) и Kafka-консьюмер (`InboxKafkaListener`: транзакция, дедупликация по позиции и messageId, fallback messageId, политика ack/retry, DLQ-политика).
- `starter-autoconfiguration`: автоконфигурация Kafka-стартеров (`txbox-producer-starter`, `txbox-consumer-starter`) — регистрируемые бины и условия, properties с префиксами `txbox.producer` / `txbox.consumer`, программная регистрация Kafka-listener'а.

### Modified Capabilities

(пусто — существующие спеки не меняются)

## Impact

- Затрагиваются только файлы под `openspec/`: новый change с дельта-спеками; после архивации — пять новых спек в `openspec/specs/`.
- Код, зависимости, API и БД не затрагиваются.
- Риск: спеки фиксируют as-is, включая осознанные ограничения (например, отсутствие автоматического DLQ в Kafka-пути) — они описаны как текущее поведение, а не как целевое.
