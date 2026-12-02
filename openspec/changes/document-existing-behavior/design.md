# Design

## Контекст

Change документирующий: спеки описывают поведение, уже реализованное в коде (`txbox-core`, `txbox-jpa`, `txbox-kafka`, `txbox-producer/*`, `txbox-consumer/*`). Источники истины при написании: исходный код модулей, AGENTS.md (раздел «Инварианты кода»), README.md. При конфликте формулировок приоритет у наблюдаемого поведения кода.

## Подход

- Пять новых capability-спек, каждая — дельта только из `ADDED Requirements` (спек ранее не было).
- Границы с существующими спеками:
  - `message-position` владеет моделью `MessagePosition` и семантикой позиционной дедупликации хранилища — новые спеки ссылаются, не повторяют.
  - `inbox-event-dispatching` владеет регистрацией и порядком вызова handler'ов — `event-model` фиксирует только аннотации как публичный API.
  - `rabbitmq-outbox` / `rabbitmq-inbox` владеют RabbitMQ-путём — новые спеки покрывают Kafka-путь и транспорт-нейтральную базу.
  - `consumer-packaging` владеет упаковкой consumer-модулей и поставкой inbox-changelog — `outbox-storage` покрывает только outbox-changelog.
- Спеки фиксируют as-is, включая известные ограничения (нет автоматического DLQ в Kafka, нет SchemaRegistry — TODO в `DomainEventScanner`).

## Зафиксированные расхождения код ↔ AGENTS.md/документация

Не зашиваются в спеки желаемым поведением; кандидаты на отдельные change:

1. **AGENTS.md: «@DomainEvent всегда с явным eventType»** — код допускает пустой `eventType` с fallback на `getSimpleName()` (`DomainEvent.eventType() default ""`, `OutboxTemplate.resolveEventType`, `DomainEventScanner`). Спека `event-model` фиксирует as-is: явный eventType либо fallback; уникальность в общем топике — требование к применению, обеспечиваемое явным значением при коллизиях.
2. **Javadoc `InboxKafkaListener` (Fatal → «DLQ через error handler в starter»)** — стартер не конфигурирует ни error handler, ни DLQ для Kafka (container factory задаёт только MANUAL ack, concurrency, pollTimeout). Согласуется с AGENTS.md «DLQ автоматически конфигурируется только в RabbitMQ-стартере»; javadoc комментарий вводит в заблуждение.
3. **Javadoc `ProcessingOutcome.Retryable` («оставить RECEIVED для retry позже»)** — в Kafka-пути Retryable бросает исключение, транзакция откатывается вместе с `save()`, запись RECEIVED не сохраняется (как и в RabbitMQ-пути). Спека `kafka-transport` фиксирует наблюдаемое поведение (откат).

## Риски

- Спеки as-is могут «заморозить» случайное поведение; смягчение: каждая спека ограничена наблюдаемыми контрактами и инвариантами AGENTS.md, без домысливания.
