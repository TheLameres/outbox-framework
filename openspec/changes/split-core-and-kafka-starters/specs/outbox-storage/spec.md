# Spec Delta

## MODIFIED Requirements

### Requirement: Таблица outbox и Liquibase-changelog

`txbox-producer-core-starter` SHALL поставлять Liquibase-changelog по прежнему classpath-пути `db/changelog/producer/v1-cumulative-changelog.xml`, создающий таблицу `txbox_outbox_events`: `message_id` (uuid, PK), `aggregate_type`, `aggregate_id`, `event_type`, `payload` (text), `headers` (jsonb), `status`, `attempt`, `last_error`, `created_at`, `claimed_at`, `processed_at`, `lock_version`. Индексы SHALL включать частичные индексы для захвата (`status IN (PENDING, IN_FLIGHT)` по `created_at`) и очистки (по `processed_at` для терминальных статусов). Changeset создания MUST быть идемпотентным (precondition на существование таблицы). Идентификаторы changeset'ов (id + author + filepath) MUST NOT меняться, чтобы существующие БД не переприменяли миграции; Kafka и RabbitMQ starters SHALL получать changelog транзитивно из core starter.

#### Scenario: Сервис получает таблицу outbox из classpath

- **WHEN** сервис подключает `txbox-producer-kafka-starter` или `txbox-producer-rabbitmq-starter` и запускает Liquibase
- **THEN** changelog резолвится из транзитивного `txbox-producer-core-starter` по прежнему пути и таблица `txbox_outbox_events` создаётся со всеми индексами

#### Scenario: Повторный прогон на существующей БД безопасен

- **WHEN** Liquibase запускается на БД, где changeset'ы outbox уже применены из прежнего `txbox-producer-starter`
- **THEN** миграции распознаются как выполненные и не применяются повторно, поскольку id, author и filepath не изменились
