# Proposal

## Why

Валидатор после change `add-rabbitmq-transport` нашёл два дефекта, из-за которых RabbitMQ-only сервис не самодостаточен:

1. **Транспорт-нейтральный код живёт в Kafka-модуле.** `InboxEventDispatcher`, `ProcessingOutcomeClassifier` и интерфейс `InboxConfiguration` лежат в `txbox-consumer-kafka`, поэтому `txbox-consumer-rabbitmq` вынужден зависеть от `txbox-consumer-kafka` — RabbitMQ-сервис тащит Kafka-клиент и Kafka-автоконфигурацию на classpath.
2. **Liquibase-changelog inbox живёт в Kafka-стартере.** `db/changelog/consumer/*` лежит в `txbox-consumer-starter`; сервис, подключающий только `txbox-consumer-rabbitmq-starter`, не получает миграцию таблицы `txbox_inbox_events` и падает на первом `save()`.

## What Changes

- Перенос транспорт-нейтральных классов из `txbox-consumer-kafka` в `txbox-consumer-api` (**BREAKING**: смена пакетов `io.txbox.consumer.kafka.{dispatcher,util,configuration}` → `io.txbox.consumer.*`):
  - `dispatcher/InboxEventDispatcher.java` → `io.txbox.consumer.dispatcher`;
  - `util/ProcessingOutcomeClassifier.java` → `io.txbox.consumer.util`;
  - `configuration/InboxConfiguration.java` → `io.txbox.consumer.configuration`, расщеплённый: в api уходит только нейтральный `domainEventBasePackages()`; Kafka-секция `kafka()` переезжает в новый суб-интерфейс `KafkaInboxConfiguration extends InboxConfiguration`, остающийся в kafka-модуле.
- В `txbox-consumer-kafka` остаётся только `listener/InboxKafkaListener.java` (+ его тесты) и Kafka-специфичная конфигурация (`InboxKafkaConfiguration`, новый `KafkaInboxConfiguration`).
- Удаление зависимости `txbox-consumer-kafka` из `txbox-consumer-rabbitmq/pom.xml` (заменяется на `txbox-consumer-api`); обновление импортов во всех потребителях (`consumer-starter`, `consumer-rabbitmq`, оба rabbitmq-starter, тесты). Перенос атомарный внутри реактора.
- Перенос changelog `db/changelog/consumer/*` из `txbox-consumer-starter` в `txbox-consumer-jpa` **с сохранением того же classpath-пути ресурсов** — идентификаторы changeset'ов (id + author + filepath) не меняются, существующие БД пользователей не ломаются.
- Удаление test-scope зависимости `txbox-consumer-rabbitmq-starter` → `txbox-consumer-starter` и ставших ненужными `spring.autoconfigure.exclude` Kafka-автоконфигов в `RabbitMqIntegrationTest` (зависимость подключалась только ради changelog).
- Обновление README.md и AGENTS.md: карта модулей (consumer-kafka — только listener; changelog — в consumer-jpa).

## Capabilities

### New Capabilities

- `consumer-packaging`: упаковка consumer-модулей — транспортная самодостаточность RabbitMQ-пути (отсутствие Kafka-зависимостей) и поставка inbox-миграции вместе с `txbox-consumer-jpa` без изменения идентификаторов changeset'ов.

### Modified Capabilities

(пусто — main specs отсутствуют, дельты к существующим спекам не требуются)

## Impact

- **Модули**: `txbox-consumer-api` (+3 класса, +тест диспетчера), `txbox-consumer-kafka` (−3 класса, −тест диспетчера), `txbox-consumer-rabbitmq` (смена зависимости и импортов), `txbox-consumer-starter` (импорты, `InboxProperties implements KafkaInboxConfiguration`, −changelog ресурсы), `txbox-consumer-jpa` (+changelog ресурсы), `txbox-consumer-rabbitmq-starter` (импорты, −test-scope зависимость, −exclude'ы).
- **API библиотеки**: **BREAKING** — пакеты `InboxEventDispatcher`, `ProcessingOutcomeClassifier`, `InboxConfiguration` меняются; интерфейс `InboxConfiguration` теряет метод `kafka()` (он переезжает в `KafkaInboxConfiguration`). Внутри реактора изменение атомарное.
- **Данные**: миграции не требуются — путь changelog и идентификаторы changeset'ов сохраняются.
- **Документация**: README.md, AGENTS.md.

## Вне скоупа

- Переименование артефактов/модулей (`txbox-consumer-kafka` и др. остаются как есть).
- Изменение поведения диспетчера, слушателей, классификатора исходов — только перемещение.
- Перенос Kafka-специфичной конфигурации (`InboxKafkaConfiguration` остаётся в kafka-модуле).
- Примеры на RabbitMQ (txbox-examples не меняются, кроме возможной правки javadoc-ссылок, если сборка их требует).
- Любые попутные рефакторинги (PONYTAIL: кратчайший дифф — перемещение с минимальной правкой импортов).
