# Proposal

## Why

`txbox-producer-starter` смешивает transport-neutral outbox с Kafka, а `txbox-producer-rabbitmq-starter` из-за зависимости на него транзитивно получает Kafka. На consumer-стороне Kafka и RabbitMQ независимо регистрируют одни и те же JPA/dispatcher-бины; разделение core и transport starters устранит лишние зависимости и дублирование без изменения семантики доставки.

## What Changes

- **BREAKING:** удалить Maven-артефакты `txbox-producer-starter` и `txbox-consumer-starter` без compatibility-фасадов; вместо них ввести `txbox-producer-core-starter` + `txbox-producer-kafka-starter` и `txbox-consumer-core-starter` + `txbox-consumer-kafka-starter`.
- Перенести transport-neutral JPA-автоконфигурацию, `OutboxTemplate`, `OutboxPoller`, maintenance, health, metrics и общие producer-properties в `txbox-producer-core-starter`; Kafka-автоконфигурацию и Kafka-properties — в `txbox-producer-kafka-starter`, зависящий на core starter.
- Перенести transport-neutral JPA-автоконфигурацию, `InboxEventDispatcher`, health, metrics и общие consumer-properties в `txbox-consumer-core-starter`; `InboxKafkaListener`, container factory, registrar и Kafka-properties — в `txbox-consumer-kafka-starter`, зависящий на core starter.
- Гарантировать отсутствие Kafka client и txbox Kafka modules, включая транзитивные зависимости, у обоих core starters и обоих RabbitMQ starters.
- Перевести оба RabbitMQ starters на core starters; удалить дублирующиеся transport-neutral consumer-автоконфигурации из `txbox-consumer-rabbitmq-starter`, оставив в нём только RabbitMQ listener/container, registrar, topology, retry и RabbitMQ-properties.
- Переключить все внутренние Maven-ссылки и примеры с удалённых артефактов на новые Kafka starters; обновить module/dependencyManagement списки, README.md, AGENTS.md и при необходимости delta specs текущего change. Основные `openspec/specs/**` во время apply не редактируются.
- Сохранить документированные внешние property keys, имена бинов, Liquibase classpath paths и поведение Kafka/RabbitMQ; переносимые классы и тесты по возможности перемещать без переписывания.

## Capabilities

### New Capabilities

Нет: существующие capabilities уже покрывают автоконфигурацию стартеров и упаковку хранилищ.

### Modified Capabilities

- `starter-autoconfiguration`: разделить требования к core/Kafka starters, закрепить состав бинов, properties и отсутствие Kafka у core/RabbitMQ starters.
- `consumer-packaging`: заменить ссылки на удалённый `txbox-consumer-starter` новыми core/Kafka artifacts и закрепить переиспользование общей consumer-автоконфигурации RabbitMQ-стартером.
- `outbox-storage`: обновить artifact, через который сервис получает outbox Liquibase changelog, не меняя classpath path и идентификаторы changeset'ов.

## Impact

- Maven-координаты и граф зависимостей producer/consumer starters; родительские и корневой POM, все примеры и их команды запуска/тестирования.
- Автоконфигурации и configuration properties в четырёх новых starter-модулях и в двух существующих RabbitMQ starter-модулях; `AutoConfiguration.imports` каждого затронутого starter.
- Существующие unit/ApplicationContextRunner/Testcontainers-тесты перемещаются вместе с проверяемым кодом; добавляются проверки dependency tree/effective POM и изоляции контекстов core/RabbitMQ от Kafka.
- Публичная точка подключения библиотеки меняется: пользователям Kafka потребуется заменить старые dependencies на `txbox-producer-kafka-starter` и `txbox-consumer-kafka-starter`. Пользователи RabbitMQ сохраняют текущие starter-координаты.
- Документация `README.md`, инварианты и команды в `AGENTS.md`, delta specs `starter-autoconfiguration`, `consumer-packaging`, `outbox-storage`; основные specs обновляются только отдельным sync после успешной финальной валидации.

## Out of Scope

- Изменение транзакционных границ listener/poller, Kafka key = `aggregateId`, retry/DLQ/topology RabbitMQ и любой другой transport semantics.
- Новые транспорты, хранилища, абстракции «на вырост», compatibility-модули или relocation POM для удалённых artifacts.
- Переписывание архивных change-артефактов и активного `openspec/changes/document-existing-behavior` без отдельной необходимости.
- Редизайн публичных Java API, схемы БД, Liquibase changeset'ов и property keys, кроме технически необходимого разделения классов properties при сохранении внешних ключей.
