# Spec Delta

## Purpose

Фиксирует упаковку consumer-модулей TxBox: транспортная самодостаточность RabbitMQ-пути (без Kafka-зависимостей) и поставка inbox-миграции Liquibase вместе с модулем хранилища, общим для всех consumer-стартеров.

## ADDED Requirements

### Requirement: RabbitMQ-консьюмер не зависит от Kafka-модулей

Модуль `txbox-consumer-rabbitmq` и стартер `txbox-consumer-rabbitmq-starter` SHALL собираться и работать без артефактов `txbox-consumer-kafka` и `txbox-consumer-starter` (compile-scope): RabbitMQ-only сервис MUST NOT получать Kafka-клиент и Kafka-автоконфигурации inbox на classpath.

#### Scenario: Зависимости RabbitMQ-модуля

- **WHEN** выполняется `mvn dependency:tree` для `txbox-consumer-rabbitmq` и `txbox-consumer-rabbitmq-starter`
- **THEN** в compile-scope дереве отсутствуют `txbox-consumer-kafka` и `txbox-consumer-starter`

#### Scenario: Сборка реактора без Kafka-зависимости у RabbitMQ

- **WHEN** выполняется `mvn clean install` всего реактора
- **THEN** сборка успешна, все тесты `txbox-consumer-rabbitmq` и `txbox-consumer-rabbitmq-starter` зелёные без зависимости от Kafka-модулей

### Requirement: Inbox-миграция поставляется с модулем хранилища

Liquibase-changelog таблицы `txbox_inbox_events` SHALL поставляться в артефакте `txbox-consumer-jpa`, чтобы любой consumer-стартер (Kafka и RabbitMQ) получал миграцию транзитивно, без зависимости от другого стартера.

#### Scenario: RabbitMQ-only сервис получает миграцию

- **WHEN** сервис подключает только `txbox-consumer-rabbitmq-starter` и запускает Liquibase с changelog по classpath-пути `db/changelog/consumer/v1-cumulative-changelog.xml`
- **THEN** changelog резолвится из classpath и таблица `txbox_inbox_events` создаётся

### Requirement: Идентификаторы changeset'ов неизменны при переносе

Перенос changelog-файлов между модулями MUST NOT менять идентификаторы changeset'ов (id + author + filepath), записанные в `DATABASECHANGELOG` существующих БД: classpath-путь ресурсов `db/changelog/consumer/...` SHALL сохраняться.

#### Scenario: Повторный прогон миграций на существующей БД

- **WHEN** Liquibase запускается на БД, где changeset'ы inbox уже применены из старого артефакта
- **THEN** изменения не применяются повторно и не падают с checksum/validation-ошибкой — changeset'ы распознаются как уже выполненные
