# outbox-storage Specification

## Purpose

JPA-хранилище outbox и общие JPA-абстракции TxBox: таблица `txbox_outbox_events` и её Liquibase-changelog, JPA-сущность и репозиторий outbox с нативным захватом пачки, общий `@MappedSuperclass` сообщений и базовый JPA-store, регистрация пакетов сущностей в persistence unit. Inbox-сторона (сущность, changelog `txbox_inbox_events`) упакована по спеке `consumer-packaging` и здесь не дублируется; позиционная дедупликация хранилища — спека `message-position`.

## Requirements

### Requirement: Таблица outbox и Liquibase-changelog

`txbox-producer-core-starter` SHALL поставлять Liquibase-changelog по прежнему classpath-пути `db/changelog/producer/v1-cumulative-changelog.xml`, создающий таблицу `txbox_outbox_events`: `message_id` (uuid, PK), `aggregate_type`, `aggregate_id`, `event_type`, `payload` (text), `headers` (jsonb), `status`, `attempt`, `last_error`, `created_at`, `claimed_at`, `processed_at`, `lock_version`. Индексы SHALL включать частичные индексы для захвата (`status IN (PENDING, IN_FLIGHT)` по `created_at`) и очистки (по `processed_at` для терминальных статусов). Changeset создания MUST быть идемпотентным (precondition на существование таблицы). Идентификаторы changeset'ов (id + author + filepath) MUST NOT меняться, чтобы существующие БД не переприменяли миграции; Kafka и RabbitMQ starters SHALL получать changelog транзитивно из core starter.

#### Scenario: Сервис получает таблицу outbox из classpath

- **WHEN** сервис подключает `txbox-producer-kafka-starter` или `txbox-producer-rabbitmq-starter` и запускает Liquibase
- **THEN** changelog резолвится из транзитивного `txbox-producer-core-starter` по прежнему пути и таблица `txbox_outbox_events` создаётся со всеми индексами

#### Scenario: Повторный прогон на существующей БД безопасен

- **WHEN** Liquibase запускается на БД, где changeset'ы outbox уже применены из прежнего `txbox-producer-starter`
- **THEN** миграции распознаются как выполненные и не применяются повторно, поскольку id, author и filepath не изменились

### Requirement: Захват пачки нативным запросом SKIP LOCKED

Репозиторий outbox SHALL захватывать пачку PENDING-записей нативным запросом с `FOR UPDATE SKIP LOCKED`, в порядке `created_at`, с ограничением по размеру пачки. Store SHALL переводить захваченные записи в IN_FLIGHT (со счётчиком попыток и временем захвата) и фиксировать это в той же транзакции захвата до её коммита.

#### Scenario: Захваченные записи видны как IN_FLIGHT после коммита

- **WHEN** транзакция захвата завершена
- **THEN** все записи пачки имеют статус IN_FLIGHT, увеличенный attempt и проставленный claimed_at

### Requirement: Общий базовый класс JPA-сущностей сообщений

Обе JPA-сущности (outbox и inbox) SHALL наследовать общий `@MappedSuperclass`: `message_id` (PK), `event_type`, `payload`, `headers` (jsonb через нативный маппинг Hibernate), `status`, `processed_at`, `last_error` (обрезается до 2000 символов), оптимистичная блокировка `@Version` (`lock_version`). equals/hashCode MUST опираться только на `messageId`. Переходы `markProcessed` / `markFailed` / `markSkipped` SHALL проставлять статус, время завершения и причину единообразно для обеих сторон.

#### Scenario: Причина ошибки обрезается до размера колонки

- **WHEN** markFailed вызван с причиной длиннее 2000 символов
- **THEN** сохраняется обрезанная строка, ошибки переполнения колонки не происходит

#### Scenario: Гонка поллера и ручного requeue защищена версией

- **WHEN** две транзакции конкурентно меняют одну запись
- **THEN** оптимистичная блокировка отклоняет вторую запись конфликтом версий

### Requirement: Общий базовый JPA-store

Базовый JPA-store SHALL предоставлять обеим сторонам единую реализацию: `wasProcessed` (запись существует и в терминальном статусе), `findById`, `purgeProcessed` (удаление терминальных записей старше retention с лимитом за вызов). Специфичные операции (getStats и пр.) MUST реализовываться наследниками под свою таблицу.

#### Scenario: wasProcessed отражает терминальность

- **WHEN** проверяется messageId записи в статусе PENDING или отсутствующей записи
- **THEN** wasProcessed возвращает false; для PROCESSED/FAILED/SKIPPED — true

### Requirement: Регистрация пакетов сущностей в persistence unit

Общий модуль txbox-jpa SHALL регистрировать пакеты сущностей TxBox в persistence unit через пост-процессоры EntityManagerFactory, собирая вклады всех `TxBoxJpaPackagesCustomizer`-бинов: каждый стартер добавляет свой пакет сущностей (`io.txbox.producer.jpa.entity`, `io.txbox.consumer.jpa.entity`), не требуя от сервиса ручной настройки сканирования.

#### Scenario: Сущности подхватываются без настройки сервиса

- **WHEN** сервис подключает стартер без явного указания пакетов сущностей
- **THEN** сущности TxBox видны Hibernate в общем persistence unit приложения
