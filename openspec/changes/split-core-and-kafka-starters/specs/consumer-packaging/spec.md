# Spec Delta

## MODIFIED Requirements

### Requirement: RabbitMQ-консьюмер не зависит от Kafka-модулей

Модуль `txbox-consumer-rabbitmq` и стартер `txbox-consumer-rabbitmq-starter` SHALL собираться и работать без `txbox-consumer-kafka`, `txbox-consumer-kafka-starter`, Kafka client и Spring Kafka. Стартер SHALL зависеть от `txbox-consumer-core-starter`; RabbitMQ-only сервис MUST NOT получать Kafka client и Kafka-автоконфигурации inbox на classpath ни прямо, ни транзитивно.

#### Scenario: Зависимости RabbitMQ-модуля

- **WHEN** выполняется `mvn dependency:tree` для `txbox-consumer-rabbitmq` и `txbox-consumer-rabbitmq-starter`
- **THEN** в compile/runtime дереве отсутствуют `txbox-consumer-kafka`, `txbox-consumer-kafka-starter`, Kafka client и Spring Kafka, а у стартера присутствует `txbox-consumer-core-starter`

#### Scenario: Сборка реактора без Kafka-зависимости у RabbitMQ

- **WHEN** выполняется `mvn clean install` всего реактора
- **THEN** сборка успешна, все тесты `txbox-consumer-rabbitmq` и `txbox-consumer-rabbitmq-starter` зелёные без зависимости от Kafka-модулей

## ADDED Requirements

### Requirement: RabbitMQ-консьюмер переиспользует core-автоконфигурацию

`txbox-consumer-rabbitmq-starter` SHALL получать JPA store, dispatcher, health, metrics, entity/repository registration и общие properties из `txbox-consumer-core-starter`. RabbitMQ-стартер MUST NOT содержать дублирующие transport-neutral автоконфигурации и SHALL регистрировать только RabbitMQ listener/container, registrar, topology, retry и transport-specific properties.

#### Scenario: Общие inbox-бины регистрируются один раз

- **WHEN** ApplicationContext запускается с consumer core и RabbitMQ автоконфигурациями
- **THEN** существует по одному `InboxStore`, `InboxEventDispatcher`, health-индикатору и metrics-бину, а повторная JPA-регистрация со стороны RabbitMQ отсутствует

#### Scenario: RabbitMQ-специфичное поведение сохранено

- **WHEN** ApplicationContext запускается с `txbox-consumer-rabbitmq-starter`
- **THEN** по-прежнему регистрируются `inboxRabbitListenerContainerFactory`, RabbitMQ listener/registrar, queue/DLX/DLQ и retry с существующими именами и настройками
