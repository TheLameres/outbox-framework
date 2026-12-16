# Tasks

## 1. Контрактный модуль `txbox-payment-api` (коммит 1)

- [x] 1.1 Создать `txbox-examples/txbox-payment-example/txbox-payment-api/pom.xml` по образцу `txbox-payment-provider-api`: `spring-web` и `io.swagger.core.v3:swagger-annotations` **без версии** (версия приходит из импортированного в `dependencyManagement` самого модуля `springdoc-openapi-bom:3.2.1` — см. design D1/D7), без Boot/стартеров; зарегистрировать модуль в `pom.xml` агрегатора `txbox-payment-example`. Проверка: `mvn -pl txbox-examples/txbox-payment-example/txbox-payment-api -am install` проходит, в дереве зависимостей нет `spring-boot`.
- [x] 1.2 Перенести DTO `CreatePaymentRequest`, `PaymentResponse`, `AccountResponse`, `ReconciliationRunResponse` из `io.txbox.payment.service.web.dto` в новый пакет `io.txbox.payment.api` (содержимое без изменений). Проверка: `txbox-payment-api` не импортирует классы приложения.
- [x] 1.3 Определить в `io.txbox.payment.api` интерфейсы `PaymentApi`, `AccountApi`, `ReconciliationApi` с `@HttpExchange`-контрактами существующих эндпоинтов (все пути/заголовки один в один с текущими контроллерами, включая `Idempotency-Key` для `POST /api/payments`). Проверка: сигнатуры соответствуют текущим сигнатурам контроллеров.

## 2. Реализация контрактов в сервисе (коммит 1)

- [x] 2.1 Добавить зависимость `txbox-payment-api` в `txbox-payment-service` и заменить автономные контроллеры на `@RestController implements PaymentApi/AccountApi/ReconciliationApi`; DTO-пакет `web.dto` удалить, `from`-фабрики перенести в DTO модуля api, как решено в design D1. Проверка: `mvn -pl ...txbox-payment-service -am test` проходит без изменений поведения.
- [x] 2.2 Прогнать существующие интеграционные тесты payment-service (Testcontainers) как регресс после переноса. Проверка: все существующие тесты зелёные, пути и ProblemDetail-контракты не изменились.

## 3. `POST /api/accounts` (коммит 2)

- [x] 3.1 Добавить `CreateAccountRequest` в `io.txbox.payment.api` (record: `accountId`, `accountType`, `currency`, `postedBalance`) и метод `create` в `AccountApi` (`POST /api/accounts`, 201). Проверка: контракт в API-модуле, валидационных аннотаций в API-модуле нет.
- [x] 3.2 Реализовать `create` в `AccountController`: бин-валидация на уровне контроллера сервиса (`@NotBlank @Size(min=1,max=64)` для `accountId`, `CUSTOMER/CLEARING` (фактический enum `AccountType`; `PROVIDER_CLEARING` — id сид-учётного счёта) для типа, `RUB` для валюты, `@PositiveOrZero` для баланса), сохранение через `AccountRepository` с нулевым резервом; для существующего `accountId` — `ConflictException` → 409, для `DataIntegrityViolationException` при конкурентном создании — тот же 409. Проверка: повтор и конкурентный повтор возвращают 409, остатки существующего счёта не меняются.
- [x] 3.3 Добавить интеграционный тест на `POST /api/accounts`: создание (201, нулевой резерв, виден в `GET`), дубликат (409), невалидный ввод (400: пустой `accountId`, `currency=USD`, отрицательный баланс), параллельное создание одного `accountId`. Проверка: тест проходит с Testcontainers.

## 5. OpenAPI-аннотации (коммит 1 + 2)

- [x] 5.1 Аннотировать интерфейсы `PaymentApi`, `AccountApi`, `ReconciliationApi` аннотациями OpenAPI 3.x (`io.swagger.v3.oas.annotations.*`): `@Tag` на интерфейсе, `@Operation` + `@ApiResponses` на каждом методе (включая `POST /api/accounts` и его 409). Проверка: аннотации лежат в `txbox-payment-api`, кроме `swagger-annotations` (из задачи 1.1, версия из springdoc-openapi-bom) новых зависимостей в API-модуле нет, springdoc не попадает в `txbox-payment-api`.
- [x] 5.2 Проверить генерацию `/v3/api-docs` после разделения модулей: `GET /v3/api-docs` в запущенном `txbox-payment-service` возвращает спецификацию со всеми эндпоинтами трёх API и их описаниями (проверка в существующем/новом интеграционном тесте или вручную через curl/Swagger UI). Проверка: описания из аннотаций интерфейсов видны в spec, дублирования в контроллерах нет.

## 6. Документация

- [x] 6.1 Обновить README примера `txbox-payment-example`: убрать фразу «Отдельного REST-эндпоинта для открытия счёта нет», описать `POST /api/accounts` с примером curl и новый модуль `txbox-payment-api`. Проверка: README не противоречит фактическому API.
- [x] 6.2 Обновить карту модулей в README/AGENTS только если структура модулей там перечислена. Проверка: `grep` по «txbox-payment» в корневых доках не оставляет устаревших списков модулей.
