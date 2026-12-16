# Spec Delta

## Purpose

Определяет внешний REST-контракт payment-service в отдельном Maven-модуле `txbox-payment-api` и REST-создание счетов, сохраняя поведение остальных эндпоинтов примера.

## ADDED Requirements

### Requirement: Контракт payment-service вынесен в отдельный модуль

REST-контракты payment-service (пути, методы, заголовки, DTO) SHALL жить в Maven-модуле `txbox-payment-api` без Spring Boot runtime и стартеров. Контроллеры `txbox-payment-service` SHALL реализовывать эти интерфейсы (`@RestController implements`).

#### Scenario: Внешний потребитель контракта

- **WHEN** другой модуль объявляет зависимость на `txbox-payment-api`
- **THEN** компиляция не требует Spring Boot runtime, транзитивных стартеров TxBox или классов приложения

#### Scenario: Существующие эндпоинты после переноса

- **WHEN** вызываются `POST /api/payments`, `GET /api/payments`, `GET /api/payments/{id}`, `GET /api/accounts`, `POST /api/reconciliations/run`, `GET /api/reconciliations/{id}`
- **THEN** пути, статусы ответов и формат ProblemDetail-ошибок не отличаются от поведения до переноса

### Requirement: HTTP-контракты задокументированы аннотациями OpenAPI 3.x

Все HTTP-контракты payment-service SHALL быть аннотированы аннотациями OpenAPI 3.x (`@Tag` на интерфейсе, `@Operation`/`@ApiResponses` на методах) в модуле `txbox-payment-api`; аннотации SHALL предоставляться зависимостью `io.swagger.core.v3:swagger-annotations` — единственной OpenAPI-зависимостью API-модуля, версия которой управляется импортированным в `dependencyManagement` самого `txbox-payment-api` `springdoc-openapi-bom:3.2.1` (явная версия в API-модуле не указывается; springdoc остаётся в runtime-приложении). Спецификация SHALL генерироваться springdoc в `/v3/api-docs` runtime-приложения без ручного дублирования описаний в контроллерах.

#### Scenario: Генерация api-docs после разделения модулей

- **WHEN** запущен `txbox-payment-service` и выполняется `GET /v3/api-docs`
- **THEN** спецификация содержит все эндпоинты `PaymentApi`, `AccountApi`, `ReconciliationApi` с тегами и описаниями из аннотаций интерфейсов

### Requirement: Счёт создаётся через REST идемпотентно по accountId

Payment-service SHALL создавать счёт по `POST /api/accounts` с уникальностью по строковому `accountId`. Существующий `accountId` MUST возвращать HTTP 409 без изменения существующего счёта и остатков. Идемпотентность по `Idempotency-Key` для счетов НЕ вводится.

#### Scenario: Создание нового счёта

- **WHEN** `POST /api/accounts` с уникальным `accountId`, `accountType=CUSTOMER`, `currency=RUB`, `postedBalance >= 0`
- **THEN** возвращается HTTP 201 с `AccountResponse`, счёт виден в `GET /api/accounts` с нулевым резервом

#### Scenario: Повтор существующего accountId

- **WHEN** тот же `accountId` отправлен повторно
- **THEN** возвращается HTTP 409 ProblemDetail, а остатки и тип существующего счёта не меняются

#### Scenario: Конкурирующие создания одного счёта

- **WHEN** два `POST /api/accounts` с одним `accountId` выполняются параллельно
- **THEN** ровно один создаёт счёт, второй получает 409, дубликата не возникает

### Requirement: Валидация CreateAccountRequest отклоняет некорректный ввод

Запрос SHALL отклоняться с HTTP 400 при: пустом `accountId` длиннее 64 символов, отсутствующем `accountType`, значении `accountType` вне `CUSTOMER`/`CLEARING` (фактический enum `AccountType`; `PROVIDER_CLEARING` — id сид-учётного счёта, а не значение типа), `currency` отличной от `RUB`, отрицательном `postedBalance`. `reservedBalance` из запроса не принимается и всегда равен 0 для нового счёта.

#### Scenario: Некорректный accountId

- **WHEN** `accountId` пуст или длиннее 64 символов
- **THEN** HTTP 400 ProblemDetail с указанием поля

#### Scenario: Неподдерживаемая валюта

- **WHEN** `currency=USD`
- **THEN** HTTP 400 ProblemDetail, счёт не создаётся
