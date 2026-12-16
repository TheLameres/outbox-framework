# Proposal

## Why

`txbox-payment-service` хранит REST-контракты (DTO и контроллеры) внутри runtime-приложения, тогда как контракт провайдера уже вынесен в отдельный модуль `txbox-payment-provider-api` (пакет `com.somecompany.payment.contract`). Это мешает внешним потребителям (клиентам payment-service в других сервисах) зависеть от контракта, не притягивая Spring Boot runtime и всё приложение. Кроме того, в примере нет способа завести новый счёт: README явно фиксирует, что счетá создаёт только Liquibase-сид, а `AccountController` даёт лишь `GET /api/accounts`.

## What Changes

- Добавить контрактный Maven-модуль `txbox-payment-api` по образцу `txbox-payment-provider-api`: чистые HTTP-интерфейсы (`@HttpExchange`) и DTO, без Spring Boot runtime, стартеров и зависимостей от приложения.
- Перенести в `txbox-payment-api` REST-контракты payment-service: `PaymentApi` (`POST/GET /api/payments`), `AccountApi` (`GET /api/accounts`, новый `POST /api/accounts`), `ReconciliationApi` (`POST /api/reconciliations/run`, `GET /api/reconciliations/{id}`) и DTO `CreatePaymentRequest`, `PaymentResponse`, `AccountResponse`, `ReconciliationRunResponse`, новый `CreateAccountRequest`.
- Контроллеры `txbox-payment-service` реализуют эти интерфейсы (`@RestController implements PaymentApi`), как `provider-simulator` реализует `ProviderPaymentApi`.
- Добавить эндпоинт `POST /api/accounts` для заведения нового счёта: уникальность по строковому `accountId` (business key), при повторе — HTTP 409, без `Idempotency-Key`.
- Сервисные Java-интерфейсы (`PaymentService`, `LedgerService`, `ReconciliationService` и их impl) остаются в `txbox-payment-service` — в API-модуль идут только внешние HTTP-контракты и DTO.
- Аннотировать HTTP-интерфейсы аннотациями OpenAPI 3.x (`io.swagger.v3.oas.annotations.*`: `@Tag`, `@Operation`, `@ApiResponses`) в `txbox-payment-api`; для этого API-модуль получает набор зависимостей по design D1: `spring-web` (аннотации `@HttpExchange`), `jakarta.validation-api` (аннотации на перенесённых DTO), `io.swagger.core.v3:swagger-annotations` (только аннотации, без runtime; без явной версии — версия подключается через импортированный в `dependencyManagement` самого модуля `springdoc-openapi-bom:3.2.1`), `txbox-payment-domain` и `txbox-payment-provider-api` (enum-типы в полях DTO), а `/v3/api-docs` и Swagger UI по-прежнему генерируются springdoc в runtime-приложении (springdoc уже подключён в примере, в API-модуль не добавляется).
- Обновить README примера (эндпоинт счетов, описание API-модуля); корневые README/AGENTS — только при необходимости (карта модулей).

## Capabilities

### New Capabilities

- `payment-service-api`: внешний REST-контракт payment-service в отдельном Maven-модуле и REST-создание счетов.

### Modified Capabilities

Нет. Контракты и поведение TxBox core/producer/consumer и других примеров не изменяются.

## Impact

- Новый модуль `txbox-examples/txbox-payment-example/txbox-payment-api` регистрируется в `pom.xml` агрегатора `txbox-payment-example`; корневой реактор не меняется.
- `txbox-payment-service` добавляет зависимость на `txbox-payment-api`; его контроллеры и DTO-пакет `io.txbox.payment.service.web.dto` сокращаются до реализации контрактов.
- Liquibase-схема не меняется: уникальность `account.id` уже обеспечена первичным ключом; новые счетá создаются через существующий `AccountRepository`.
- Модули фреймворка и другие примеры не редактируются.

## Out of Scope

- Мультивалютность: пример остаётся только RUB (масштаб 2), `currency` в `CreateAccountRequest` фиксируется значением `RUB`.
- `Idempotency-Key` для счетов, PATCH/DELETE счетов, закрытие счетов, транзакции между счетами.
- Перенос сервисных Java-интерфейсов или доменных сущностей в API-модуль.
- Declarative HTTP-клиент payment-service (интерфейсы пригодны для него в будущем, но клиент в этом change не создаётся).
- Изменения ReconciliationApi-поведения: только перенос контракта.
