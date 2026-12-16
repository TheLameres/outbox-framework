# starter-autoconfiguration Specification

## Purpose

Автоконфигурация Kafka-стартеров TxBox: что регистрируют `txbox-producer-starter` и `txbox-consumer-starter`, properties с префиксами `txbox.producer` / `txbox.consumer`, программная регистрация Kafka-listener'а. Сервис подключает только нужные стартеры; RabbitMQ-стартеры — спеки `rabbitmq-outbox` / `rabbitmq-inbox`, упаковка consumer-модулей — `consumer-packaging`.

## Requirements

### Requirement: Подключение стартеров через AutoConfiguration.imports

`txbox-producer-core-starter` SHALL регистрировать `OutboxEntityAutoConfiguration` и transport-neutral `OutboxAutoConfiguration`; `txbox-producer-kafka-starter` SHALL регистрировать Kafka-автоконфигурацию продюсера и получать core starter транзитивно. `txbox-consumer-core-starter` SHALL регистрировать `InboxEntityAutoConfiguration` и transport-neutral `InboxAutoConfiguration`; `txbox-consumer-kafka-starter` SHALL регистрировать Kafka-автоконфигурацию консьюмера и получать core starter транзитивно. Регистрация SHALL выполняться через `META-INF/spring/org.springframework.boot.autoconfigure.AutoConfiguration.imports`, после JPA-автоконфигураций Spring Boot и общей JPA-автоконфигурации TxBox; transport-specific конфигурации MUST применяться после соответствующей core-конфигурации. RabbitMQ starters SHALL получать core-конфигурации транзитивно и регистрировать только свои transport-specific конфигурации. Producer-стартеры MUST NOT подключать consumer-конфигурацию и наоборот.

#### Scenario: Сервис с одним producer-стартером получает только outbox-бины

- **WHEN** приложение подключает только `txbox-producer-kafka-starter`
- **THEN** регистрируются core-бины outbox (store, template, поллер) и Kafka-публикатор, а бины inbox отсутствуют

#### Scenario: RabbitMQ-консьюмер получает общие бины из core

- **WHEN** приложение подключает только `txbox-consumer-rabbitmq-starter`
- **THEN** transport-neutral inbox-бины регистрируются core starter один раз, а Kafka listener, container factory и registrar отсутствуют

### Requirement: Конфигурация продюсера через txbox.producer

Core starter продюсера SHALL связывать валидируемые общие properties `txbox.producer`: `enabled=true`; `polling` (enabled=true, interval=1s, batch-size=100, virtual-threads=true, concurrency=64, in-flight-timeout=5m); `retry` (max-attempts=5, send-timeout=10s); `maintenance` (enabled=true, retention=7d, interval=1h, batch-size=10000). Kafka starter SHALL связывать секцию `txbox.producer.kafka` с прежними дефолтами: routing=SUFFIX, topic-suffix=-events, fixed-topic=domain.events, topic-by-event-type. Внешние property keys и дефолты MUST NOT измениться при разделении классов properties.

#### Scenario: Конфигурация по умолчанию работает без properties

- **WHEN** сервис с producer Kafka-стартером не задаёт ни одного свойства `txbox.producer.*`
- **THEN** применяются задокументированные дефолты, поллер работает с интервалом 1s и пачкой 100, Kafka-маршрутизация использует SUFFIX

#### Scenario: Существующие Kafka-properties продолжают связываться

- **WHEN** сервис задаёт `txbox.producer.kafka.routing=FIXED` и `txbox.producer.kafka.fixed-topic=orders.events`
- **THEN** Kafka-конфигурация использует эти значения без переименования ключей

### Requirement: Бины и условия автоконфигурации продюсера

Transport-neutral `OutboxAutoConfiguration` в core starter SHALL регистрировать `JpaOutboxStore`, `OutboxTemplate`, health-индикатор, поллер (`@ConditionalOnMissingBean`), обслуживание (`@ConditionalOnMissingBean`), менеджер расписаний и метрики (при наличии Micrometer). Kafka-автоконфигурация SHALL регистрировать `DestinationResolver` по настройке маршрутизации (SUFFIX / FIXED / BY_EVENT_TYPE) и `KafkaOutboxPublisher` — оба с `@ConditionalOnMissingBean`, позволяя сервису переопределить. Имена существующих бинов MUST сохраняться.

#### Scenario: Сервис переопределяет публикатор собственным бином

- **WHEN** в контексте с producer Kafka-стартером зарегистрирован собственный бин `OutboxPublisher`
- **THEN** автоконфигурация не создаёт `KafkaOutboxPublisher`, поллер использует бин сервиса

#### Scenario: Core starter работает с пользовательским транспортом

- **WHEN** приложение подключает `txbox-producer-core-starter` и предоставляет собственные `OutboxPublisher` и `DestinationResolver`
- **THEN** регистрируются transport-neutral outbox-бины, а Kafka-публикатор и Kafka client отсутствуют

### Requirement: Конфигурация консьюмера через txbox.consumer

Core starter консьюмера SHALL связывать валидируемые общие properties `txbox.consumer`: `jpa.batch-size=10`, `domain-event-base-packages` (пустой список по умолчанию — сканирование по пакетам приложения). Kafka starter SHALL связывать секцию `txbox.consumer.kafka`: topic=domain.events, group-id=inbox-consumer, concurrency=1, poll-timeout-ms=3000; topic и group-id обязательны непустыми, concurrency и poll-timeout-ms положительны. Внешние property keys и дефолты MUST NOT измениться; общие properties SHALL одинаково использоваться Kafka и RabbitMQ starters.

#### Scenario: Пустой топик отклоняется валидацией

- **WHEN** сервис с consumer Kafka-стартером задаёт пустое значение `txbox.consumer.kafka.topic`
- **THEN** контекст не стартует с ошибкой валидации properties

#### Scenario: RabbitMQ использует общий пакет сканирования событий

- **WHEN** сервис с consumer RabbitMQ-стартером задаёт `txbox.consumer.domain-event-base-packages`
- **THEN** общий диспетчер из core starter использует указанные пакеты без дублирующей transport-specific настройки

### Requirement: Бины и контейнер автоконфигурации консьюмера

Transport-neutral `InboxAutoConfiguration` в core starter SHALL регистрировать `JpaInboxStore`, `InboxEventDispatcher`, health-индикатор и метрики. Kafka-автоконфигурация SHALL регистрировать `InboxKafkaListener`, фабрику контейнера `inboxListenerContainerFactory` (AckMode MANUAL, concurrency и poll-timeout из properties) и регистратор listener'а. Регистратор SHALL программно регистрировать Kafka-endpoint после готовности приложения: топик и group-id из конфигурации, метод `listen(ConsumerRecord, Acknowledgment)`, бин — Spring-прокси слушателя, чтобы `@Transactional` применялся. Имена существующих бинов и endpoint MUST сохраняться.

#### Scenario: Listener стартует после готовности приложения

- **WHEN** приложение с consumer Kafka-стартером подняло контекст (ApplicationReadyEvent)
- **THEN** Kafka-endpoint зарегистрирован в реестре слушателей и начинает потребление топика из конфигурации

#### Scenario: Транзакционность listen обеспечена прокси

- **WHEN** регистратор связывает endpoint с методом listen
- **THEN** endpoint указывает на Spring-бин слушателя (прокси), а не на сырой экземпляр, — транзакция открывается на каждое сообщение

#### Scenario: RabbitMQ не создаёт дубликаты общих бинов

- **WHEN** подключён `txbox-consumer-rabbitmq-starter`, получающий core starter транзитивно
- **THEN** в контексте существует по одному общему store, dispatcher, health-индикатору и metrics-бину, а RabbitMQ-конфигурация добавляет только listener, container factory, registrar и топологию

### Requirement: Транспортная изоляция starter-зависимостей

Оба core starters и оба RabbitMQ starters MUST NOT получать Kafka client, Spring Kafka или txbox Kafka modules ни прямо, ни транзитивно. Kafka starters SHALL транзитивно поставлять соответствующий core starter и существующий txbox Kafka transport module. Удалённые `txbox-producer-starter` и `txbox-consumer-starter` MUST NOT оставаться в reactor, dependencyManagement или dependency tree.

#### Scenario: Dependency tree core starters не содержит Kafka

- **WHEN** проверяются resolved dependency trees и фактический `<dependencies>` effective POM обоих core starters
- **THEN** в них отсутствуют Kafka client, Spring Kafka, `txbox-kafka`, `txbox-producer-kafka` и `txbox-consumer-kafka`; наследуемый `<dependencyManagement>` не учитывается

#### Scenario: Dependency tree RabbitMQ starters не содержит Kafka

- **WHEN** проверяются resolved dependency trees и фактический `<dependencies>` effective POM обоих RabbitMQ starters
- **THEN** в них присутствует соответствующий core starter и отсутствуют Kafka client, Spring Kafka и все txbox Kafka modules; наследуемый `<dependencyManagement>` не учитывается

#### Scenario: Kafka starters сохраняют полный состав зависимостей

- **WHEN** сервис подключает `txbox-producer-kafka-starter` или `txbox-consumer-kafka-starter`
- **THEN** соответствующий core starter и существующий Kafka transport module доступны транзитивно без дополнительной dependency на core
