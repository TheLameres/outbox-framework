# AGENTS.md

Инструкции для AI-агентов, работающих с репозиторием outbox-framework.
Полное описание проекта — в `README.md` (единый источник правды); здесь только инварианты и указатели.

## 1. Проект и стек

TxBox — библиотека паттернов Transactional Outbox/Inbox для микросервисов на Spring Boot.
Исследовательский проект: at-least-once доставка + идемпотентная обработка = effectively-once.

- Java 25, Spring Boot 4.1.1, Spring Kafka 4.1.1
- Jackson 3.x (`tools.jackson`), PostgreSQL 17 (`jsonb`, `FOR UPDATE SKIP LOCKED`), Liquibase
- Сборка: Maven, многомодульный реактор
- Корневой namespace фреймворка — `io.txbox`; примеры — `com.somecompany.examples`, `io.coffeeshop`

## 2. Структура модулей

Детальное дерево — в README («Структура модулей»). Краткая карта:

- `txbox-core`, `txbox-jpa`, `txbox-kafka` — общая база (модель событий, JPA-абстракции, Kafka-конвертеры)
- `txbox-producer/*` — исходящая сторона (outbox): `*-api`, `*-jpa`, `*-kafka`, `*-starter`
- `txbox-consumer/*` — входящая сторона (inbox): `*-api`, `*-jpa`, `*-kafka`, `*-starter`
- `txbox-examples/*` — демо: `txbox-full-example` (один процесс), `txbox-coffeeshop-example` (сага из трёх сервисов)

Сервис подключает только нужные стартеры: `txbox-producer-starter`, `txbox-consumer-starter` или оба.

## 3. Инварианты кода

Эти правила фиксированы; изменение — только через осознанное решение с правкой README и этого файла.

- Методы `@InboxEventHandler` держатся без `@Transactional`: транзакцию открывает `InboxKafkaListener`, и обработчик исполняется внутри неё — обработка и отметка в inbox идут в одной транзакции. `@Transactional` на методе создал бы вторую транзакционную границу и лишнюю проксификацию внутри уже открытой TX.
- `OutboxPoller` — три отдельные транзакции, это осознанное решение: claim (`REQUIRES_NEW`, `FOR UPDATE SKIP LOCKED` → `IN_FLIGHT`), publish вне транзакции (параллельно на виртуальных потоках), applyOutcomes (`REQUIRES_NEW`: `PROCESSED` / назад в `PENDING` / `FAILED`).
- `@DomainEvent` всегда с явным `eventType` — имя едет в заголовок `txbox-event-type` и должно быть уникальным в общем топике.
- Ключ партиции Kafka = `aggregateId` — сохраняет порядок событий одного агрегата.

## 4. Команды сборки и тестов

- `mvn clean install` — весь реактор с тестами (`-DskipTests` — без тестов)
- `mvn -pl txbox-consumer/txbox-consumer-starter -am test` — интеграционные тесты
- Интеграционные тесты требуют запущенный Docker (Testcontainers: PostgreSQL + Kafka)
- Требования окружения: JDK 25, Maven 3.9+, Docker

## 5. Известные ограничения

Текущее состояние, не баги:

- Транспорт — только Kafka (RabbitMQ в проработке)
- Хранилище — только PostgreSQL (`jsonb`, `SKIP LOCKED`)
- DLQ для `Fatal`-исходов автоматически не конфигурируется в стартере
- Дедупликация inbox завязана на Kafka-координаты `partition/offset`
