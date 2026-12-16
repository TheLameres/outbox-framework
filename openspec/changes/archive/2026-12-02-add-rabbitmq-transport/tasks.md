# Tasks

## 1. MessagePosition в core + миграция JPA/Liquibase + перевод Kafka-пути

- [x] 1.1 Создать `io.txbox.core.model.MessagePosition` (sealed interface: `Kafka(int partition, long offset)`, `RabbitMq()`) в txbox-core; проверка: `mvn -pl txbox-core test` зелёный
- [x] 1.2 Атомарный рефакторинг «модель + сущность + стор + все вызовы» (неделим: `InboxMessageEntity.toMessage()` и `JpaInboxStore.save()` используют старый конструктор и `partition()/offset()`, а txbox-consumer-kafka зависит от txbox-consumer-jpa — частичная правка не компилируется): заменить в `InboxMessage` поля `int partition, long offset` на `MessagePosition position`; обновить `InboxMessageKafkaConverter` (txbox-kafka); обновить `InboxMessageEntity` (`partition/offset` → `Integer/Long` nullable, поле `transport`, маппинг `from()`/`toMessage()` на `MessagePosition`); заменить в `InboxStore` `findByKafkaPosition(int, long)` на `findByPosition(MessagePosition)`; обновить `JpaInboxStore` (`findByPosition`: Kafka → поиск по координатам, RabbitMq → `Optional.empty()`; идемпотентный `save()` с учётом позиции без координат); перевести `InboxKafkaListener` на `MessagePosition.Kafka` (fallback messageId из «partition:offset» сохранён); обновить тесты `InboxEventDispatcherTest`, `InboxKafkaListenerTest`, `RetryableLossTest`; проверка: `mvn -pl txbox-consumer/txbox-consumer-kafka -am test` зелёный (включает сборку consumer-jpa), новый юнит-кейс «две RabbitMQ-записи без координат не конфликтуют» зелёный
- [x] 1.3 Перенести `TxBoxHeaders` из `io.txbox.kafka.header` (txbox-kafka) в `io.txbox.core.header` (txbox-core), удалить старый класс, обновить импорты в конвертерах txbox-kafka, `InboxKafkaListener` и тестах, использующих константы; проверка: `mvn -pl txbox-consumer/txbox-consumer-kafka -am test` зелёный
- [x] 1.4 Добавить Liquibase-changeset `consumer-002-transport-neutral-position` в `txbox-consumer-starter` (`transport varchar(20) NOT NULL DEFAULT 'KAFKA'`, drop NOT NULL на `partition_idx`/`offset_val`, откат) и включить в `v1-cumulative-changelog.xml`; проверка: интеграционный тест миграции на Testcontainers — Kafka-строки сохраняют координаты, unique-защита Kafka работает, RabbitMQ-строки `(NULL, NULL)` вставляются; интеграционные тесты `txbox-consumer-starter` зелёные
- [x] 1.5 Регрессия этапа: `mvn clean install` — весь реактор с существующими Kafka-тестами (включая `IntegrationRetryableTest`) зелёный

## 2. Базовый модуль txbox-rabbitmq

- [x] 2.1 Создать модуль `txbox-rabbitmq` (pom, зависимость `spring-boot-starter-amqp` из BOM, зависимость на txbox-core), добавить в корневой `pom.xml`; проверка: `mvn -pl txbox-rabbitmq compile` успешен
- [x] 2.2 Реализовать конвертер `OutboxMessage → org.springframework.amqp.core.Message` (payload, заголовки `TxBoxHeaders`, messageId в `MessageProperties.messageId` и заголовок); проверка: юнит-тест раундтрипа заголовков зелёный
- [x] 2.3 Реализовать конвертер AMQP Message → `InboxMessage` с позицией `RabbitMq` (messageId из заголовка `txbox-message-id`, иначе AMQP messageId, иначе — признак фатального сообщения); проверка: юнит-тесты трёх веток messageId зелёные

## 3. Модуль txbox-producer-rabbitmq

- [x] 3.1 Создать модуль `txbox-producer/txbox-producer-rabbitmq` и зарегистрировать его в `txbox-producer/pom.xml` (в `<modules>`, по образцу `txbox-producer-kafka`); проверка: `mvn -pl txbox-producer/txbox-producer-rabbitmq -am compile` успешен
- [x] 3.2 Реализовать `RabbitMqOutboxPublisher implements OutboxPublisher`: RabbitTemplate + publisher confirms (`CorrelationData`), классификация исходов в `PublishOutcome` (ack → Published, nack/таймаут → Retryable, ошибки сериализации/маршрутизации → Fatal), routing key из `DestinationResolver`; проверка: юнит-тесты классификации исходов зелёные

## 4. Модуль txbox-consumer-rabbitmq

- [x] 4.1 Создать модуль `txbox-consumer/txbox-consumer-rabbitmq` и зарегистрировать его в `txbox-consumer/pom.xml` (в `<modules>`, по образцу `txbox-consumer-kafka`); проверка: `mvn -pl txbox-consumer/txbox-consumer-rabbitmq -am compile` успешен
- [x] 4.2 Реализовать `InboxRabbitListener` по образцу `InboxKafkaListener`: одна `@Transactional(noRollbackFor = AmqpRejectAndDontRequeueException.class)`-TX (дедуп по messageId → save → dispatch → applyOutcome), обработчики исполняются внутри TX без `@Transactional`; `noRollbackFor` нужен, чтобы при Fatal транзакция коммитилась с `markFailed`, а исключение уходило контейнеру (см. design.md D5); проверка: юнит-тесты listener'а зелёные (Success/Skipped/Fatal/Retryable ветки, дубликат завершённого messageId подтверждается без вызова обработчиков)
- [x] 4.3 Реализовать семантику исходов: Success/Skipped → нормальный возврат (ack); Fatal → `markFailed` + `AmqpRejectAndDontRequeueException` с коммитом TX (noRollbackFor) — DLQ без retry; Retryable → `RuntimeException` с откатом TX (включая `save()` — записи в inbox не остаётся) для retry-интерцептора; проверка: юнит-тесты зелёные, включая «Fatal не попадает в retry», «отметка FAILED сохраняется при reject» и «при Retryable запись в inbox не сохраняется (TX откачена)»

## 5. Стартеры

- [x] 5.1 Создать `txbox-producer/txbox-producer-rabbitmq-starter` (регистрация в `txbox-producer/pom.xml`): автоконфигурация `RabbitMqOutboxPublisher`, декларация topic-exchange `txbox.events`, настройка publisher confirms, properties с префиксом `txbox.producer.rabbitmq.*` (конвенция `OutboxProperties`); проверка: `ApplicationContextRunner`-тест — бины регистрируются при наличии подключения, exchange-декларация присутствует
- [x] 5.2 Создать `txbox-consumer/txbox-consumer-rabbitmq-starter` (регистрация в `txbox-consumer/pom.xml`): автоконфигурация слушателя и контейнера (`SimpleRabbitListenerContainerFactory`, программная регистрация по образцу `InboxKafkaListenerRegistrar`), явный `setDefaultRequeueRejected(false)` на контейнере (дефолт spring-rabbit — requeue, без этого DLQ не сработает), декларация очереди (имя = routing key, `x-dead-letter-exchange: txbox.dlx`, `x-single-active-consumer`), DLX `txbox.dlx`, DLQ `<имя-очереди>.dlq`; properties с префиксом `txbox.consumer.rabbitmq.*` (конвенция `InboxProperties`); проверка: `ApplicationContextRunner`-тест — бины, декларации топологии и настройка `defaultRequeueRejected=false` присутствуют
- [x] 5.3 Настроить retry-интерцептор (`RetryInterceptorBuilder`, stateful=false) с properties `txbox.consumer.rabbitmq.retry.max-attempts`, `initial-interval`, `multiplier`, `max-interval`; добавить рядом с retry-конфигурацией комментарий `shortcut: нет per-message TTL retry-очередей — повторы в памяти консьюмера; убирать при необходимости отложенного retry без блокировки очереди (см. design.md D5)`; проверка: тест биндинга properties + юнит-тест, что после исчерпания попыток исключение уходит наружу (reject без requeue), + комментарий присутствует в коде
- [x] 5.4 Проверить регистрацию всех новых модулей: `txbox-rabbitmq` — в корневом `pom.xml` (modules + dependencyManagement), стартеры — в `txbox-producer/pom.xml` и `txbox-consumer/pom.xml`; проверка: `mvn clean install -DskipTests` собирает весь реактор

## 6. Интеграционные тесты (Testcontainers: RabbitMQ + PostgreSQL)

- [x] 6.1 Сквозной тест publish → consume: событие через `OutboxTemplate` доезжает до обработчика, inbox-запись PROCESSED; проверка: тест зелёный при запущенном Docker
- [x] 6.2 Тест дедупликации по messageId: повторная доставка того же messageId не вызывает обработчик; проверка: тест зелёный
- [x] 6.3 Тест Retryable: временная ошибка → redelivery → успех; и отдельно — исчерпание попыток → сообщение в `<очередь>.dlq`, а записи в inbox нет (TX откачена вместе с save; redelivery выполняет обработку заново — как в Kafka-пути, см. `RetryableLossTest`); проверка: оба сценария зелёные
- [x] 6.4 Тест Fatal: постоянная ошибка → запись FAILED сохранена (TX закоммичена через noRollbackFor), сообщение в `<очередь>.dlq`, повторных доставок нет; проверка: тест зелёный
- [x] 6.5 Полная регрессия: `mvn clean install` — Kafka- и RabbitMQ-тесты зелёные вместе; проверка: сборка реактора успешна

## 7. Документация

- [x] 7.1 Обновить README.md: RabbitMQ в список поддерживаемых транспортов, новые модули в структуру, конфигурация `txbox.producer.rabbitmq.*` / `txbox.consumer.rabbitmq.*`, ограничения (нет per-aggregate порядка, in-memory retry, один активный консьюмер); проверка: разделы «Структура модулей», «Конфигурация», «Гарантии и ограничения» отражают RabbitMQ
- [x] 7.2 Обновить AGENTS.md: новые инварианты (обработчики внутри TX `InboxRabbitListener`, Fatal → reject без requeue, топология `<очередь>.dlq`, RabbitMQ без позиционной дедупликации), карта новых модулей; проверка: разделы «Структура модулей», «Инварианты кода», «Известные ограничения» актуальны
- [x] 7.3 Прогнать `openspec validate add-rabbitmq-transport --strict` и устранить замечания; проверка: валидация проходит

## Workflow follow-up

- Архивировать change после завершения реализации и ревью (`openspec archive`).
