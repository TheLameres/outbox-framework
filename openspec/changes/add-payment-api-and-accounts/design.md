# Design

## Контекст

`txbox-payment-service` — Spring Boot 4.1.2 приложение (`io.txbox.payment.service`) с REST-контроллерами в `web` и DTO в `web.dto`. Рядом уже существует образец контрактного модуля `txbox-payment-provider-api`: пакет `com.somecompany.payment.contract`, интерфейсы с аннотациями `@HttpExchange`/`@PostExchange`/`@GetExchange` (Spring Framework 6+ HTTP interface annotations, работают и для MVC-реализаций), records-DTO, никаких runtime-зависимостей кроме `spring-web`.

## D1. Что входит в `txbox-payment-api`

Только внешние HTTP-контракты и DTO:

- `PaymentApi` — `POST /api/payments` (с заголовком `Idempotency-Key`), `GET /api/payments`, `GET /api/payments/{id}`;
- `AccountApi` — `GET /api/accounts`, новый `POST /api/accounts`;
- `ReconciliationApi` — `POST /api/reconciliations/run`, `GET /api/reconciliations/{id}`;
- DTO: `CreatePaymentRequest`, `PaymentResponse`, `AccountResponse`, `ReconciliationRunResponse` (перенос из `web.dto`), новый `CreateAccountRequest`.

Пакет: `io.txbox.payment.api` (контракты сервиса, в отличие от `com.somecompany.payment.contract` для провайдера). Фактический набор зависимостей модуля:

- `spring-web` — аннотации `HttpExchange` и `@RequestBody`;
- `jakarta.validation-api` — только аннотации: DTO переносились «с содержимым без изменений» и сохранили валидационные аннотации (`@NotBlank`, `@PositiveOrZero` и т.п.), так что они часть контракта; имплементация/валидатор в модуле отсутствуют;
- `io.swagger.core.v3:swagger-annotations` без явной версии — лёгкий артефакт только с аннотациями OpenAPI 3.x, необходимый для `@Tag`/`@Operation`/`@ApiResponses` на HTTP-интерфейсах; версию даёт импортированный в `dependencyManagement` самого модуля `springdoc-openapi-bom:3.2.1` (BOM даёт `swagger-annotations:3.0.0`) — см. D7 о смене родителя;
- `txbox-payment-domain` и `txbox-payment-provider-api` — enum-типы, используемые в полях DTO.

Без `spring-boot`, Jackson-аннотаций и классов приложения; версию `swagger-annotations` в API-модуле указывать не нужно.

Альтернатива «вынести и сервисные интерфейсы» отклонена: `PaymentService`/`LedgerService` — внутренние слои приложения, их вынос создаёт API без потребителей и усложняет пример.

Исполнение валидации остаётся на стороне реализации (`txbox-payment-service`): `@Valid`-проверка и валидатор живут в контроллере сервиса. API-модуль зависит только от `jakarta.validation-api` (аннотации на перенесённых DTO — см. выше), без имплементации валидатора. Форма контракта — интерфейс с сигнатурами; сигнатуры включают заголовки, пути и валидационные аннотации DTO, но не механизм их проверки.

## D2. Реализация в сервисе

Контроллеры меняются с автономных `@RestController`-классов на `@RestController implements PaymentApi` и т.д. — тот же паттерн, что в `provider-simulator`. DTO из `web.dto` переносятся в `io.txbox.payment.api` (пакет меняется, в сервисе остаются только mapper-строки вида `AccountResponse.from(entity)` — статические фабрики можно оставить в DTO или перенести маппинг в контроллер; предпочтение — оставить `from`-фабрику в DTO, как сейчас).

`AccountController` получает конструкторную зависимость на `AccountRepository` (уже есть) и метод `create`. Создание счёта — только через статическую фабрику `AccountEntity.open(id, accountType, currency, postedBalance)`: у `AccountEntity` protected no-arg конструктор (для JPA) и нет сеттеров (только `@Getter`), фабрика жёстко закрепляет инвариант «резерв = 0» и проставляет `createdAt`/`updatedAt`. Схема и сиды не меняются: `id` — строковый business key и первичный ключ, Liquibase-сид тестового счёта сохраняется.

## D3. `POST /api/accounts` и идемпотентность

Идемпотентность по естественной уникальности `accountId` (primary key), без `Idempotency-Key`:

- новый `accountId` → 201 с `AccountResponse`;
- существующий `accountId` → HTTP 409 ProblemDetail «Account already exists: <id>» (существующий `ConflictException` → 409 в `ApiExceptionHandler`; новый класс исключений не вводится, используем `ConflictException`);
- конкуренция → `DataIntegrityViolationException` ловится в сервисном слое контроллера и транслируется в тот же 409.

Контракт `CreateAccountRequest` (record):

- `accountId` — `@NotBlank @Size(min=1, max=64)`;
- `accountType` — `@NotNull`, значения по фактическому enum `AccountType = {CUSTOMER, CLEARING}`; `PROVIDER_CLEARING` — не значение типа, а id сид-учётного (clearing) счёта в Liquibase (`LedgerService.CLEARING_ACCOUNT_ID`);
- `currency` — `@NotNull`, только `RUB` (пример одномонетный);
- `postedBalance` — `@NotNull @PositiveOrZero`, `BigDecimal`, масштаб 2;
- `reservedBalance` не принимается от клиента — новый счёт всегда создаётся с резервом 0 (инвариант: резерв возникает только из жизненного цикла платежа).

Ответ: 201 + `AccountResponse` (те же поля, что в `GET /api/accounts`).

## D4. Инварианты

- Счёт создаётся только с нулевым резервом; `postedBalance >= 0`.
- Дубликат `accountId` не изменяет существующий счёт и его остатки (409, никаких upsert).
- Схема БД не меняется; сиды Liquibase сохраняются (демо-счёт по-прежнему есть после старта).
- Поведение остальных эндпоинтов (пути, статусы, ProblemDetail-ошибки) не меняется — только физический перенос контрактов.

## D5. OpenAPI-аннотации (Springdoc)

Аннотации OpenAPI 3.x (`io.swagger.v3.oas.annotations.*`) размещаются в контрактном модуле `txbox-payment-api` на HTTP-интерфейсах (для компиляции модулю нужна только лёгкая зависимость `io.swagger.core.v3:swagger-annotations` без явной версии, управляемая через импортированный в `dependencyManagement` самого модуля `springdoc-openapi-bom:3.2.1`; BOM даёт `swagger-annotations:3.0.0` — см. D1/D7; springdoc в API-модуль не добавляется):

- `@Tag` на интерфейсе (`PaymentApi`, `AccountApi`, `ReconciliationApi` — по одному тегу на API);
- `@Operation` и `@ApiResponses` на методах (описание операции + нестандартные коды ответов, например 409 для `POST /api/accounts`).

Springdoc остаётся в runtime-приложении `txbox-payment-service` (зависимость уже есть в `txbox-payment-example/pom.xml`): контроллеры `implements`-ят аннотированные интерфейсы, springdoc читает аннотации с интерфейсов, поэтому `/v3/api-docs` и Swagger UI генерируются корректно после разделения модулей без ручного дублирования описаний в контроллерах. Отдельный модуль для OpenAPI не вводится; springdoc и иные runtime-зависимости в API-модуль не добавляются — из зависимостей, связанных с OpenAPI, у `txbox-payment-api` только `swagger-annotations` (без версии в POM модуля; версия приходит из springdoc-openapi-bom). Полный набор зависимостей модуля — в D1. Входит в коммит 1 (аннотируются перенесённые интерфейсы), новый эндпоинт `POST /api/accounts` аннотируется в коммите 2.

## D6. Коммиты

Два логических коммита:

1. «payment-example: extract txbox-payment-api contract module» — новый модуль, перенос DTO и интерфейсов, `implements` в контроллерах; поведение идентично (регрессии нет по определению, кроме package rename).
2. «payment-example: add POST /api/accounts» — `CreateAccountRequest`, `create` в `AccountController`/`AccountApi`, тест, README.

## D7. Родитель pom-ов контрактных модулей (фактическая реализация)

pom-ы `txbox-payment-api`, `txbox-payment-domain` и `txbox-payment-provider-api` detached от корневой цепочки наследования: родитель — `spring-boot-starter-parent:4.1.2` (остальные модули примера по-прежнему дети POM `txbox-payment-example`). Причина: корневой POM несёт глобальные `<dependencies>` (Boot-стартеры), которые Maven протекает во все модули по цепочке наследования, а Maven 3 не позволяет потомку отказаться от унаследованной зависимости — «чистому» контрактному модулю Boot-артефакты в дереве запрещены (задача 1.1). У `txbox-payment-domain` — exclusion'ы на транзитивные зависимости `txbox-core` (wildcard) и `lombok`.

Следствие для `txbox-payment-api`: `springdoc-openapi-bom:3.2.1` импортируется в `dependencyManagement` самого модуля, а не родительского POM примера (см. D1).

Осознанный трейдофф: версии и свойства дублируются в трёх pom вместо наследования от корня; в коде оставлены `shortcut:`-комментарии с условием устранения дублей (когда глобальные зависимости корня перестанут протекать в «чистые» модули).
