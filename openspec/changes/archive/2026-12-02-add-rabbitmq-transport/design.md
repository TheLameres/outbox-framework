# Design: add-rabbitmq-transport

## Context

Мотивация и скоуп — в proposal.md. Текущее состояние, важное для дизайна:

- `InboxMessage` (record в `txbox-core`) содержит `int partition, long offset`; fallback
  `messageId` вычисляется как `UUID.nameUUIDFromBytes("partition:offset")` в
  `InboxKafkaListener`.
- `InboxStore.findByKafkaPosition(int, long)`; `JpaInboxStore.save()` идемпотентен по
  позиции и по `messageId` (PK).
- Таблица `txbox_inbox_events`: колонки `partition_idx integer NOT NULL`,
  `offset_val bigint NOT NULL`, unique-ограничение `uk_txbox_inbox_kafka_position
  (partition_idx, offset_val)`. Changelog живёт в `txbox-consumer-starter`
  (`db/changelog/consumer/`).
- `TxBoxHeaders` (`io.txbox.kafka.header`, модуль `txbox-kafka`) — константы имён
  заголовков `txbox-*`; используются конвертерами обеих сторон Kafka.
- `OutboxPublisher` — чистый интерфейс (`publish → PublishOutcome`), `OutboxPoller` от
  транспорта не зависит и не меняется.
- `InboxKafkaListener`: одна `@Transactional`-TX: дедуп по позиции → сборка
  `InboxMessage` → `save` → `dispatcher.dispatch` → `applyOutcome`; `Retryable` —
  исключение наружу.

## Goals / Non-Goals

**Goals:**

- RabbitMQ как второй транспорт обеих сторон с той же семантикой надёжности, что Kafka.
- Транспорт-нейтральное хранение inbox: одна таблица, одна сущность, одна миграция без
  потери существующих данных.
- Нулевое изменение поведения Kafka-пути (регрессия — только существующими тестами).

**Non-Goals:**

- Микс транспортов в одном сервисе, per-aggregate порядок в RabbitMQ, per-message TTL
  retry-очереди, DLQ для Kafka (см. «Вне скоупа» в proposal.md).
- Абстракции «на вырост» сверх `MessagePosition`: никаких `Transport`/`BrokerClient`-
  интерфейсов — стороны и так разведены по существующим `OutboxPublisher` / listener-ам.

## Decisions

### D1. Форма MessagePosition — sealed-тип в txbox-core

```java
// io.txbox.core.model.MessagePosition
public sealed interface MessagePosition {
    record Kafka(int partition, long offset) implements MessagePosition {}
    record RabbitMq() implements MessagePosition {}
}
```

`InboxMessage` заменяет `int partition, long offset` на `MessagePosition position`.
`InboxStore.findByKafkaPosition(int, long)` → `findByPosition(MessagePosition)`.

- Kafka-семантика дедупликации не меняется: `JpaInboxStore.findByPosition` при
  `Kafka`-позиции ищет по `(partition_idx, offset_val)`, fallback `messageId` в
  `InboxKafkaListener` остаётся `nameUUIDFromBytes("partition:offset")`.
- Для `RabbitMq`-позиции позиционной дедупликации нет: `findByPosition` возвращает
  `Optional.empty()`, дедупликация — только по `messageId` (PK), чего достаточно, т.к.
  конвертер всегда проставляет `txbox-message-id`.
- **Почему sealed, а не nullable-поля или Map атрибутов:** exhaustive `switch` без
  default ловит добавление третьего транспорта компилятором; nullable-координаты
  размазывали бы проверки по коду.
- **Почему `RabbitMq()` без полей, а не с deliveryTag:** `deliveryTag` живёт в рамках
  одного канала и не годится как ключ дедупликации между redelivery — хранить его в БД
  бессмысленно.

### D2. Миграция схемы без переноса данных

Новый changeset `consumer-002-transport-neutral-position`:

1. `addColumn transport varchar(20) NOT NULL DEFAULT 'KAFKA'` — существующие строки
   автоматически получают `'KAFKA'`.
2. `dropNotNullConstraint` на `partition_idx` и `offset_val`.

Unique-ограничение `uk_txbox_inbox_kafka_position` **не трогаем**: в PostgreSQL NULL-ы в
unique-индексе различны, поэтому RabbitMQ-строки `(NULL, NULL)` не конфликтуют между
собой, а защита Kafka-строк по `(partition, offset)` сохраняется в полном объёме.
Данные не копируются и не переписываются — обратная совместимость обеспечена самой
формой миграции. Откат: обратный changeset (`SET NOT NULL` невозможен при наличии
RabbitMQ-строк — откат описан в Migration Plan).

`InboxMessageEntity`: `partition/offset` → `Integer/Long` (nullable), новое поле
`transport`; `toMessage()` собирает `Kafka`-позицию при не-null координатах, иначе
`RabbitMq()`.

### D3. TxBoxHeaders переезжает в txbox-core

Имена заголовков (`txbox-message-id`, `txbox-event-type`, …) — транспорт-нейтральный
контракт: их читают конвертеры обоих транспортов. Новый дом —
`io.txbox.core.header.TxBoxHeaders` в `txbox-core` (от него уже зависят и `txbox-kafka`,
и будущий `txbox-rabbitmq`). Класс в `txbox-kafka` удаляется, все импорты обновляются —
алиас не оставляем: фреймворк и все его модули живут в одном реакторе, переход атомарен.
**Альтернатива** (дублировать константы в txbox-rabbitmq) отклонена: два источника правды
для одного wire-формата.

### D4. Продюсер: RabbitMqOutboxPublisher + существующий DestinationResolver

- `RabbitMqOutboxPublisher implements OutboxPublisher` (интерфейс уже чистый, поллер не
  трогаем). Публикация через `RabbitTemplate` с `CorrelationData` + publisher confirms:
  подтверждение брокера → `Published`, nack/таймаут → `Retryable`, ошибки
  сериализации/топологии → `Fatal` (зеркально классификации в `KafkaOutboxPublisher`).
- Маршрутизация: один **topic-exchange `txbox.events`**, routing key = результат
  существующего `DestinationResolver` (например `domain.events`). Так Kafka-модель
  «топик» отображается на AMQP без нового конфиг-API; очередь консьюмера биндится тем же
  ключом.
- Заголовки и payload — через конвертер `OutboxMessage → org.springframework.amqp.core.Message`
  в новом модуле `txbox-rabbitmq` (зеркало `OutboxMessageKafkaConverter`, те же
  `TxBoxHeaders`). `messageId` проставляется и в `MessageProperties.messageId`, и в
  заголовок `txbox-message-id`.

### D5. Консьюмер: InboxRabbitListener + штатный retry spring-rabbit

`InboxRabbitListener` зеркалит цикл `InboxKafkaListener` в одной `@Transactional`-TX:
дедуп по `messageId` → сборка `InboxMessage` (`RabbitMq`-позиция) → `save` →
`dispatcher.dispatch` → `applyOutcome`:

| Исход      | Действие listener'а                                          | Эффект брокера                | Статус inbox |
|------------|--------------------------------------------------------------|-------------------------------|--------------|
| `Success`  | нормальный возврат                                           | ack                           | `PROCESSED`  |
| `Skipped`  | нормальный возврат                                           | ack                           | `SKIPPED`    |
| `Fatal`    | `markFailed` + `AmqpRejectAndDontRequeueException` (TX коммитится — см. ниже) | reject без requeue → DLQ | `FAILED` |
| `Retryable`| `RuntimeException` → откат TX                                | retry-интерцептор, затем DLQ  | записи нет   |

- **Retryable:** `RetryOperationsInterceptor` (stateful=false, через
  `RetryInterceptorBuilder`) на listener-контейнере: повторы с настраиваемым backoff
  (`txbox.consumer.rabbitmq.retry.max-attempts`, `initial-interval`, `multiplier`,
  `max-interval` — префикс по существующей конвенции `txbox.consumer.*` из
  `InboxProperties`, а не отдельный `txbox.rabbitmq.*`). Исключение откатывает TX
  **вместе с `save()`** — записи в inbox не остаётся вовсе, ровно как в Kafka-пути
  сегодня (подтверждено `RetryableLossTest`: «Транзакция откатилась → ничего не
  сохранилось»); redelivery выполняет обработку заново. Вариант «сохранять RECEIVED в
  отдельной TX» отклонён: он ломает инвариант атомарности обработки и отметки в inbox.
  После исчерпания попыток исключение уходит наружу; на контейнере явно выставлено
  `defaultRequeueRejected=false` (дефолт spring-rabbit — requeue, без этой настройки
  сообщение вернулось бы в очередь и цикл стал бы бесконечным) → reject без requeue →
  DLX → DLQ. Свой retry не пишем.
  `shortcut: нет per-message TTL retry-очередей — повторы идут в памяти консьюмера и
  блокируют очередь при single-active-consumer; убирать, когда понадобится отложенный
  retry без блокировки очереди (retry-очереди с TTL + dead-letter обратно)`.
- **Fatal:** `AmqpRejectAndDontRequeueException` — RuntimeException, и бросок из
  `@Transactional`-метода по умолчанию откатил бы TX вместе с `markFailed`. Выбранный
  вариант: `@Transactional(noRollbackFor = AmqpRejectAndDontRequeueException.class)` на
  listen()-методе — TX **коммитится** (`markFailed` сохраняется), исключение уходит в
  контейнер, который делает reject без requeue → DLX → DLQ (`AmqpRejectAndDontRequeueException`
  штатно обходит retry-интерцептор). **Обоснование выбора** против альтернативы «бросок
  вне транзакционной границы (обёртка/адаптер после коммита)»: noRollbackFor зеркалит
  существующую Kafka-семантику — там dispatcher перехватывает исключение обработчика и
  возвращает `Fatal`, поэтому TX тоже коммитится, включая частичные бизнес-изменения
  Fatal-обработчика; обёртка добавила бы новый слой косвенности ради поведения, которое
  Kafka-путь уже имеет. Оговорка: частичные бизнес-изменения Fatal-обработчика
  коммитятся — это осознанно и одинаково в обоих транспортах; обработчики, которым это
  недопустимо, обязаны сами компенсировать изменения до возврата Fatal.
  Инвариант «Fatal не перезаписывается дубликатом» сохраняется: дубликат завершённой
  записи завершается ack.
- Позиционная дедупликация (шаг 1 Kafka-listener'а) в RabbitMQ-версии отсутствует —
  дедуп только по `messageId` (см. D1).

### D6. Топология декларируется consumer-стартером

`txbox-consumer-rabbitmq-starter` декларирует (через `Queue`/`Exchange`/`Binding`-бины,
spring-amqp сам создаёт их при старте):

- topic-exchange `txbox.events`;
- основную очередь (имя = routing key, напр. `domain.events`) с аргументами
  `x-dead-letter-exchange: txbox.dlx` и `x-single-active-consumer: true`;
- DLX `txbox.dlx` (topic) и DLQ `<имя-очереди>.dlq`, привязанную к DLX тем же routing
  key.

Помимо деклараций топологии стартер настраивает listener-контейнер: retry-интерцептор
(D5) и явный `defaultRequeueRejected=false` — без него исчерпанное retry-сообщение
вернулось бы в очередь вместо DLQ.

`txbox-producer-rabbitmq-starter` декларирует только exchange `txbox.events` и собирает
`RabbitMqOutboxPublisher`. Разделение как у Kafka: producer не знает про очереди
консьюмера.

**Порядок событий агрегата** в коде не гарантируем: `x-single-active-consumer` даёт
последовательную обработку одним консьюмером, но без партиционирования гарантии Kafka
не воспроизводятся — ограничение документируется в README (задача документации).

### D7. Структура модулей зеркалит Kafka

```
txbox-rabbitmq                    — конвертеры Outbox/InboxMessage ↔ AMQP Message (spring-amqp)
txbox-producer/txbox-producer-rabbitmq          — RabbitMqOutboxPublisher
txbox-producer/txbox-producer-rabbitmq-starter  — автоконфиг продюсера (exchange, confirms)
txbox-consumer/txbox-consumer-rabbitmq          — InboxRabbitListener
txbox-consumer/txbox-consumer-rabbitmq-starter  — автоконфиг консьюмера (топология, retry, properties)
```

Namespace — `io.txbox.rabbitmq`, `io.txbox.producer.rabbitmq`,
`io.txbox.consumer.rabbitmq` (по образцу kafka-модулей). Регистрация модулей — по
существующей структуре агрегаторов: в корневой `pom.xml` добавляется только
`txbox-rabbitmq` (плюс новые артефакты в `dependencyManagement`); вложенные модули
регистрируются в агрегаторах — `txbox-producer-rabbitmq(-starter)` в
`txbox-producer/pom.xml`, `txbox-consumer-rabbitmq(-starter)` в `txbox-consumer/pom.xml`
(так же, как зарегистрированы kafka-модули). `spring-boot-starter-amqp` — единственная
новая зависимость, версия из BOM Spring Boot.

Слушатель регистрируется программно (`RabbitListenerEndpointRegistrar` /
`SimpleRabbitListenerContainerFactory`), по образцу `InboxKafkaListenerRegistrar`, —
без аннотаций в библиотечном коде, конфигурация через properties с префиксом
`txbox.consumer.rabbitmq.*` (`queue` и т.п.) — по конвенции `InboxProperties`
(`txbox.consumer`).

### D8. Обработчик внутри TX — инвариант сохраняется

Как и в Kafka-пути, `InboxRabbitListener` открывает TX, обработчики
`@InboxEventHandler` исполняются внутри неё без собственного `@Transactional`. Это
фиксируется как новый инвариант в AGENTS.md (задача документации).

## Risks / Trade-offs

- [Регрессия Kafka-пути при переработке core/JPA] → Этап 1 tasks.md изолирован:
  переработка + миграция + перевод Kafka-пути идут первыми, существующие юнит- и
  интеграционные тесты (`IntegrationRetryableTest` и др.) — регрессионный контроль
  до начала RabbitMQ-модулей.
- [In-memory retry блокирует очередь при single-active-consumer: одно «отравленное»
  сообщение задерживает поток до исчерпания попыток] → Осознанно (`shortcut:` в D5);
  backoff ограничен настройками, после исчерпания сообщение уходит в DLQ и очередь
  освобождается.
- [`x-single-active-consumer` снижает пропускную способность (один активный консьюмер
  на очередь)] → Осознанное упрощение ради последовательности; масштабирование —
  несколько очередей/routing keys, документируется как ограничение.
- [Fallback messageId для RabbitMQ отсутствует: сообщение без `txbox-message-id` и без
  AMQP messageId нельзя дедуплицировать] → Конвертер продюсера всегда проставляет оба;
  входящее сообщение без идентификатора классифицируется как `Fatal` (не роняем
  очередь вечным retry).
- [Rollback миграции при уже записанных RabbitMQ-строках] → см. Migration Plan.

## Migration Plan

1. Деплой: Liquibase-changeset `consumer-002` применяется при старте сервиса до поднятия
   слушателей — существующие Kafka-строки нетронуты, новые колонки получают дефолты.
2. Kafka-консьюмеры продолжают работать без перенастройки: их записи читаются как
   `Kafka`-позиция (координаты NOT NULL → `transport='KAFKA'`).
3. Rollback кода до версии без `MessagePosition`: старый код требует `NOT NULL` на
   координатах — откат возможен только если RabbitMQ-строк ещё нет; иначе предварительно
   удалить/архивировать строки с `transport='RABBITMQ'`. Откат самой миграции
   (обратный changeset) симметричен: `SET NOT NULL` пройдёт только после очистки
   RabbitMQ-строк.

## Open Questions

- Точные дефолты retry (`max-attempts`, интервалы backoff) — подобрать при реализации по
  образцу Kafka-дефолтов (`retry.max-attempts: 5`); на спеки и разбивку задач не влияет.
