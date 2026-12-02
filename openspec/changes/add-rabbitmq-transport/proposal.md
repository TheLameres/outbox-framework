# Proposal: add-rabbitmq-transport

## Why

TxBox поддерживает только Kafka, а RabbitMQ значится «в проработке». Пользователям нужен
второй, альтернативный транспорт для обеих сторон паттерна — outbox (публикация) и inbox
(потребление) — чтобы подключать библиотеку в сервисах, где инфраструктурный стандарт —
RabbitMQ. Kafka при этом остаётся полноценным транспортом без изменений семантики.

Предпосылка: дедупликация inbox сейчас завязана на Kafka-координаты `partition/offset`
(колонки `NOT NULL`, метод `InboxStore.findByKafkaPosition`, поля в `InboxMessage`).
Чтобы RabbitMQ-сторона могла жить в той же БД-схеме, вводится транспорт-нейтральная
абстракция позиции сообщения — осознанная большая переработка core/JPA (цена согласована).

## What Changes

- **BREAKING (внутренний API фреймворка):** `io.txbox.core.model.InboxMessage` — вместо
  полей `int partition, long offset` появляется `MessagePosition position` (sealed-тип:
  `Kafka(partition, offset)` / `RabbitMq()` без координат). Kafka-путь сохраняет текущую
  семантику дедупликации по `(partition, offset)`.
- **BREAKING (внутренний API):** `InboxStore.findByKafkaPosition(int, long)` заменяется на
  `findByPosition(MessagePosition)`.
- **txbox-consumer-jpa:** `InboxMessageEntity` — `partition/offset` становятся nullable,
  добавляется колонка `transport`. Liquibase-миграция **без потери данных**: существующие
  Kafka-строки получают `transport = 'KAFKA'`, координаты сохраняются, unique-ограничение
  по позиции продолжает работать (PostgreSQL считает NULL-ы различными — строки RabbitMQ
  с NULL-координатами не конфликтуют).
- **TxBoxHeaders переносится** из `txbox-kafka` (`io.txbox.kafka.header`) в `txbox-core`
  (`io.txbox.core.header`): имена заголовков — транспорт-нейтральный контракт, нужны обоим
  транспортам. Алиасов не оставляем — все использования обновляются в рамках change.
- **Новые модули (зеркалят Kafka-структуру):**
  - `txbox-rabbitmq` — конвертеры `OutboxMessage ↔ AMQP Message`, общие для обеих сторон;
  - `txbox-producer-rabbitmq` — `RabbitMqOutboxPublisher implements OutboxPublisher`
    (RabbitTemplate + publisher confirms; `OutboxPoller` не меняется);
  - `txbox-consumer-rabbitmq` — `InboxRabbitListener`, зеркалящий семантику
    `InboxKafkaListener`: одна TX save → dispatch → applyOutcome, обработчик внутри TX,
    дедуп по messageId, `Success/Fatal/Skipped` — завершение, `Retryable` — исключение;
  - `txbox-producer-rabbitmq-starter`, `txbox-consumer-rabbitmq-starter` — автоконфигурация,
    декларация топологии (exchange, очередь с `x-single-active-consumer`, DLX, DLQ
    `<имя-очереди>.dlq`), properties retry (`txbox.consumer.rabbitmq.retry.*` — по
    существующей конвенции `txbox.consumer.*` / `txbox.producer.*`).
- **Retryable/Fatal в RabbitMQ — через штатные механизмы spring-rabbit** (свой retry не
  пишем): `Retryable` → исключение из listener → retry-интерцептор → исчерпание попыток →
  reject без requeue → DLX → DLQ. `Fatal` → `markFailed` в БД + reject без requeue → DLQ.
  Осознанное упрощение (нет per-message TTL retry-очередей) фиксируется `shortcut:`-пометкой.
- **Интеграционные тесты** на Testcontainers (RabbitMQ + PostgreSQL), зеркально
  `IntegrationRetryableTest`: end-to-end publish→consume, дедуп по messageId,
  Retryable → redelivery → DLQ после исчерпания попыток, Fatal → DLQ. Прогон существующих
  Kafka-тестов — регрессионный контроль этапа переработки core.
- **Документация:** README.md (RabbitMQ из «в проработке» в поддерживаемые транспорты,
  новые модули, ограничения), AGENTS.md (новые инварианты).

## Capabilities

### New Capabilities

- `message-position`: транспорт-нейтральная позиция сообщения inbox (`MessagePosition`),
  дедупликация по позиции и/или messageId, схема хранения и миграция без потери данных,
  неизменность Kafka-семантики.
- `rabbitmq-outbox`: публикация outbox-событий в RabbitMQ — конвертация, заголовки,
  publisher confirms, классификация исходов в `PublishOutcome`, автоконфигурация продюсера.
- `rabbitmq-inbox`: потребление из RabbitMQ — слушатель с транзакционной семантикой inbox,
  дедупликация, retry/DLQ-семантика через spring-rabbit, автодекларация топологии
  (очередь, DLX, DLQ, single active consumer).

### Modified Capabilities

— (основных спецификаций в проекте пока нет; изменяемое поведение Kafka-пути зафиксировано
в `message-position` как требование неизменности семантики).

## Вне скоупа

- Пример в `txbox-examples` — следующий шаг проекта.
- Микс транспортов в одном сервисе (не запрещаем, но не поддерживаем).
- Гарантии порядка событий per-aggregate в RabbitMQ (очередь с `x-single-active-consumer`
  и документированное ограничение; Kafka-гарантию через partition key не воспроизводим).
- Per-message TTL retry-очереди RabbitMQ (осознанное упрощение, `shortcut:` в design.md).
- DLQ для Kafka-консьюмера (там остаётся как есть).
- Транспорты кроме Kafka и RabbitMQ (SNS, HTTP — упомянуты в javadoc `OutboxPublisher`,
  не реализуются).

## Impact

- **Код:** `txbox-core` (InboxMessage, новый MessagePosition, TxBoxHeaders),
  `txbox-kafka` (импорты TxBoxHeaders, конвертеры), `txbox-consumer-api` (InboxStore),
  `txbox-consumer-jpa` (сущность, стор), `txbox-consumer-kafka` (InboxKafkaListener и
  тесты), `txbox-consumer-starter` (changelog consumer/), регистрация модулей:
  корневой `pom.xml` (только `txbox-rabbitmq` + dependencyManagement),
  `txbox-producer/pom.xml` и `txbox-consumer/pom.xml` (вложенные rabbitmq-модули).
- **Новые модули:** `txbox-rabbitmq`, `txbox-producer-rabbitmq`,
  `txbox-producer-rabbitmq-starter`, `txbox-consumer-rabbitmq`,
  `txbox-consumer-rabbitmq-starter`.
- **Зависимости:** `spring-boot-starter-amqp` (spring-rabbit) в новых модулях; версии
  управляются BOM Spring Boot, новых внешних зависимостей сверх AMQP-стартера нет.
- **БД:** миграция `txbox_inbox_events` (Liquibase, обратная совместимость данных).
- **API библиотеки:** ломается только внутренний контракт (`InboxMessage`, `InboxStore`);
  пользовательский API (`@InboxEventHandler`, `OutboxTemplate`, `OutboxPublisher`) не меняется.
- **Тесты:** существующие Kafka-тесты — регрессия; новые интеграционные тесты требуют Docker.
