# AGENTS.md

Инструкции для AI-агентов, работающих с репозиторием outbox-framework.
Полное описание проекта — в `README.md` (единый источник правды); здесь только инварианты и указатели.

## 1. Проект и стек

TxBox — библиотека паттернов Transactional Outbox/Inbox для микросервисов на Spring Boot.
Исследовательский проект: at-least-once доставка + идемпотентная обработка = effectively-once.

- Java 25, Spring Boot 4.1.2, Spring Kafka 4.1.2
- Jackson 3.x (`tools.jackson`), PostgreSQL 17 (`jsonb`, `FOR UPDATE SKIP LOCKED`), Liquibase
- Сборка: Maven, многомодульный реактор
- Корневой namespace фреймворка — `io.txbox`; примеры — `com.somecompany.examples`, `io.coffeeshop`,
  `com.somecompany.payment` и `io.txbox.payment` (пример платежа)

## 2. Структура модулей

Детальное дерево — в README («Структура модулей»). Краткая карта:

- `txbox-core`, `txbox-jpa`, `txbox-kafka`, `txbox-rabbitmq` — общая база (модель событий,
  JPA-абстракции, Kafka- и RabbitMQ-конвертеры)
- `txbox-producer/*` — исходящая сторона (outbox): `*-api`, `*-jpa`, `*-kafka`,
  `*-core-starter`, `*-kafka-starter`, `*-rabbitmq`, `*-rabbitmq-starter`
- `txbox-consumer/*` — входящая сторона (inbox): `*-api` (контракты, `InboxEventDispatcher`,
  `ProcessingOutcomeClassifier`, `InboxConfiguration`), `*-jpa` (+ Liquibase-changelog inbox),
  `*-kafka` (только `InboxKafkaListener` + Kafka-конфигурация),
  `*-core-starter`, `*-kafka-starter`, `*-rabbitmq`, `*-rabbitmq-starter`
- `txbox-examples/*` — демо: `txbox-full-example` (один процесс), `txbox-coffeeshop-example` (сага из трёх сервисов),
  `txbox-payment-example` (внешний платёж: `txbox-payment-domain`, `txbox-payment-provider-api`, `txbox-payment-api`, `txbox-payment-service`, `txbox-payment-provider-simulator`, `txbox-payment-ui` (Vaadin UI, порт 8086); Kafka, две базы, ledger и сверка)

Сервис подключает только нужные стартеры: `txbox-producer-kafka-starter` + `txbox-consumer-kafka-starter`
(Kafka) или `txbox-producer-rabbitmq-starter` + `txbox-consumer-rabbitmq-starter` (RabbitMQ).

## 3. Инварианты кода

Эти правила фиксированы; изменение — только через осознанное решение с правкой README и этого файла.

- Методы `@InboxEventHandler` держатся без `@Transactional`: транзакцию открывает `InboxKafkaListener` (или `InboxRabbitListener`), и обработчик исполняется внутри неё — обработка и отметка в inbox идут в одной транзакции. `@Transactional` на методе создал бы вторую транзакционную границу и лишнюю проксификацию внутри уже открытой TX.
- `OutboxPoller` — три отдельные транзакции, это осознанное решение: claim (`REQUIRES_NEW`, `FOR UPDATE SKIP LOCKED` → `IN_FLIGHT`), publish вне транзакции (параллельно на виртуальных потоках), applyOutcomes (`REQUIRES_NEW`: `PROCESSED` / назад в `PENDING` / `FAILED`).
- `@DomainEvent` всегда с явным `eventType` — имя едет в заголовок `txbox-event-type` и должно быть уникальным в общем топике.
- Ключ партиции Kafka = `aggregateId` — сохраняет порядок событий одного агрегата.
- `InboxRabbitListener`: Fatal → `markFailed` + `AmqpRejectAndDontRequeueException` с коммитом TX (`@Transactional(noRollbackFor = ...)` на listen-методе), retry-интерцептор это исключение обходит; Retryable → `RuntimeException` с откатом TX вместе с `save()` — записи в inbox не остаётся.
- RabbitMQ-топология декларируется consumer-стартером: очередь = routing key, DLX `txbox.dlx`, DLQ `<имя-очереди>.dlq`, `x-single-active-consumer`; на контейнере явный `defaultRequeueRejected=false` (иначе исчерпавшее retry сообщение зациклится вместо DLQ).
- Дедупликация inbox в RabbitMQ — только по `messageId`: `MessagePosition.RabbitMq` без координат, позиционный поиск возвращает empty.

## 4. Команды сборки и тестов

- `mvn clean install` — весь реактор с тестами (`-DskipTests` — без тестов)
- `mvn -pl txbox-consumer/txbox-consumer-kafka-starter -am test` — интеграционные тесты (Kafka)
- `mvn -pl txbox-consumer/txbox-consumer-rabbitmq-starter -am test` — интеграционные тесты (RabbitMQ)
- `mvn -pl txbox-examples/txbox-payment-example/txbox-payment-service -am test` — тесты примера платежа (Testcontainers)
- `docker compose up -d --build` из `txbox-examples/txbox-payment-example` — Compose примера (8084/8085, PostgreSQL на 5436, Kafka на 29093)
- Интеграционные тесты требуют запущенный Docker (Testcontainers: PostgreSQL + Kafka/RabbitMQ)
- Требования окружения: JDK 25, Maven 3.9+, Docker

## 5. Известные ограничения

Текущее состояние, не баги:

- Транспорты: Kafka и RabbitMQ (альтернативно; микс в одном сервисе не поддерживается)
- Хранилище — только PostgreSQL (`jsonb`, `SKIP LOCKED`)
- DLQ для `Fatal`-исходов автоматически конфигурируется только в RabbitMQ-стартере
- Позиционная дедупликация inbox (по `partition/offset`) — только Kafka; RabbitMQ — по `messageId`
- RabbitMQ: нет гарантии порядка событий per-aggregate; retry в памяти консьюмера
  (без per-message TTL retry-очередей); один активный консьюмер на очередь
- `txbox-payment-example`: только RUB (масштаб 2), только Kafka, без reversal/chargeback;
  демонстрационные креды и открытые REST endpoints без production security
