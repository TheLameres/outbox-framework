# Spec Delta

## Purpose

Автоконфигурация Kafka-стартеров TxBox: что регистрируют `txbox-producer-starter` и `txbox-consumer-starter`, properties с префиксами `txbox.producer` / `txbox.consumer`, программная регистрация Kafka-listener'а. Сервис подключает только нужные стартеры; RabbitMQ-стартеры — спеки `rabbitmq-outbox` / `rabbitmq-inbox`, упаковка consumer-модулей — `consumer-packaging`.

## ADDED Requirements

### Requirement: Подключение стартеров через AutoConfiguration.imports

Каждый стартер SHALL регистрировать свои автоконфигурации через `META-INF/spring/org.springframework.boot.autoconfigure.AutoConfiguration.imports`: продюсер — `OutboxEntityAutoConfiguration` и `OutboxAutoConfiguration`, консьюмер — `InboxEntityAutoConfiguration` и `InboxAutoConfiguration`. Автоконфигурации MUST применяться после JPA-автоконфигураций Spring Boot и общей JPA-автоконфигурации TxBox. Сервис подключает только нужные стартеры: producer-стартер не тянет consumer-конфигурацию и наоборот.

#### Scenario: Сервис с одним producer-стартером получает только outbox-бины

- **WHEN** приложение подключает только `txbox-producer-starter`
- **THEN** регистрируются бины outbox (store, template, поллер, публикатор), бины inbox отсутствуют

### Requirement: Конфигурация продюсера через txbox.producer

Стартер продюсера SHALL связывать валидируемые properties с префиксом `txbox.producer` с дефолтами: `enabled=true`; `polling` (enabled=true, interval=1s, batch-size=100, virtual-threads=true, concurrency=64, in-flight-timeout=5m); `retry` (max-attempts=5, send-timeout=10s); `maintenance` (enabled=true, retention=7d, interval=1h, batch-size=10000); `kafka` (routing=SUFFIX, topic-suffix=-events, fixed-topic=domain.events, topic-by-event-type).

#### Scenario: Конфигурация по умолчанию работает без properties

- **WHEN** сервис не задаёт ни одного свойства `txbox.producer.*`
- **THEN** применяются задокументированные дефолты, поллер работает с интервалом 1s и пачкой 100

### Requirement: Бины и условия автоконфигурации продюсера

`OutboxAutoConfiguration` SHALL регистрировать: `JpaOutboxStore`, `OutboxTemplate`, health-индикатор, поллер (`@ConditionalOnMissingBean`), обслуживание (`@ConditionalOnMissingBean`), менеджер расписаний, метрики (при наличии Micrometer). Kafka-часть (`@ConditionalOnClass(KafkaTemplate)`) SHALL регистрировать `DestinationResolver` по настройке маршрутизации (SUFFIX / FIXED / BY_EVENT_TYPE) и `KafkaOutboxPublisher` — оба с `@ConditionalOnMissingBean`, позволяя сервису переопределить.

#### Scenario: Сервис переопределяет публикатор собственным бином

- **WHEN** в контексте зарегистрирован собственный бин `OutboxPublisher`
- **THEN** автоконфигурация не создаёт KafkaOutboxPublisher, поллер использует бин сервиса

### Requirement: Конфигурация консьюмера через txbox.consumer

Стартер консьюмера SHALL связывать валидируемые properties с префиксом `txbox.consumer`: `kafka` (topic=domain.events, group-id=inbox-consumer, concurrency=1, poll-timeout-ms=3000 — обязательные непустые значения с дефолтами), `jpa.batch-size=10`, `domain-event-base-packages` (пустой список по умолчанию — сканирование по пакетам приложения).

#### Scenario: Пустой топик отклоняется валидацией

- **WHEN** задано пустое значение `txbox.consumer.kafka.topic`
- **THEN** контекст не стартует с ошибкой валидации properties

### Requirement: Бины и контейнер автоконфигурации консьюмера

`InboxAutoConfiguration` SHALL регистрировать: `JpaInboxStore`, `InboxEventDispatcher`, `InboxKafkaListener`, фабрику контейнера `inboxListenerContainerFactory` (AckMode MANUAL, concurrency и poll-timeout из properties), регистратор listener'а, health-индикатор и метрики. Регистратор SHALL программно регистрировать Kafka-endpoint после готовности приложения: топик и group-id из конфигурации, метод `listen(ConsumerRecord, Acknowledgment)`, бин — Spring-прокси слушателя, чтобы `@Transactional` применялся.

#### Scenario: Listener стартует после готовности приложения

- **WHEN** приложение подняло контекст (ApplicationReadyEvent)
- **THEN** Kafka-endpoint зарегистрирован в реестре слушателей и начинает потребление топика из конфигурации

#### Scenario: Транзакционность listen обеспечена прокси

- **WHEN** регистратор связывает endpoint с методом listen
- **THEN** endpoint указывает на Spring-бин слушателя (прокси), а не на сырой экземпляр, — транзакция открывается на каждое сообщение
