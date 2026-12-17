# Design

## Context

Пример `txbox-payment-example` управляется только через REST (`8084` payment-service, `8085` provider-simulator) — README требует curl-команд для каждого шага демо. Контрактный модуль `txbox-payment-api` уже вынесен (`@HttpExchange`-интерфейсы `PaymentApi`/`AccountApi`/`ReconciliationApi` + DTO) и по javadoc «пригоден для declarative-клиентов других сервисов». В репозитории уже есть паттерн тонкого Vaadin-UI: `txbox-coffeeshop-example/txbox-coffeeshop-ui/` (агрегатор с `vaadin.version=25.3.7`, `vaadin-bom`, `vaadin-maven-plugin`, runnable с `vaadin-spring-boot-starter` + `spring-boot-starter-restclient`, `@ImportHttpServices`, адаптер ошибок `UiClientAdapter`). Общий `docker/Dockerfile` собирает любой модуль примера через `MODULE_PATH`.

Мотивация — см. proposal.md (Why); требования — см. specs/payment-demo-ui/spec.md.

## Goals / Non-Goals

**Goals:**

- Отдельный Spring Boot-процесс UI на Vaadin Flow, собираемый теми же `mvn`-командами и тем же Dockerfile, что остальные модули примера.
- Повторное использование `txbox-payment-api` без копий DTO и без локальных дубликатов HTTP-интерфейсов.
- Воспроизведение проверенного coffeeshop-паттерна UI (структура pom, регистрация клиентов, обработка ошибок) с минимальными отличиями.

**Non-Goals:**

- Авторизация/логин, кастомные темы и полировка (стандартная Lumo), realtime-обновления.
- Reconciliation-экраны, операции провайдера, IKYC-инфраструктура (см. Out of Scope в proposal.md).
- Изменения `txbox-payment-api`, payment-service, provider-simulator и модулей фреймворка.

## Decisions

### D1. Один runnable-модуль `txbox-payment-ui`, без вложенного агрегатора

Новый модуль `txbox-examples/txbox-payment-example/txbox-payment-ui` — единственный runnable Spring Boot-модуль; он же держит `vaadin.version`, импорт `vaadin-bom`, `vaadin-maven-plugin` (goal `build-frontend`) и `finalName=app`. Регистрируется в `<modules>` агрегатора `txbox-payment-example`.

Альтернатива — двухуровневая схема как у coffeeshop (агрегатор `packaging=pom` + runnable внутри) — отклонена: она нужна там, где UI-модулей несколько или pom-конфигурация шарится; здесь один процесс, и вложенность добавила бы pom без содержания.

`shortcut: один модуль без вложенного агрегатора — если появится второй UI-процесс примера, вынести общую Vaadin-конфигурацию в агрегатор по образцу txbox-coffeeshop-ui.`

### D2. Vaadin 25.3.7 — единственная совместимая с Boot 4.1 линейка

- Vaadin 24.x поддерживает Spring Boot 3.x и не поддерживает Boot 4 — отклонена. Vaadin 25 требует Java 21+ и Spring Boot 4.1+ — совместима с Java 25 / Boot 4.1.2 (проверено в sibling-change `enhance-coffeeshop-saga-choreography` D7 по Context7 `/vaadin/docs` и метаданным `com.vaadin:vaadin-bom`: стабильная `25.3.7`, `25.4.0` — только RC). Версия фиксируется `25.3.7` — та же, что у coffeeshop UI, чтобы оба демо-UI жили на одной линейке.
- Подключение — как в coffeeshop: `vaadin-bom` в `dependencyManagement` модуля, `vaadin-spring-boot-starter` в зависимостях, `vaadin-maven-plugin` с goal `build-frontend` для production-бандла. Зависимость `vaadin-dev` не добавляется (live reload для демо не нужен).
- Тема — стандартная Lumo без `AppShell`-кастомизаций и без `@StyleSheet(Aura.STYLESHEET)` (в отличие от coffeeshop, где Aura уже подключена исторически): минимум стилизации по брифу.

### D3. REST-клиент — контрактные интерфейсы `txbox-payment-api` через Boot 4 HTTP Service Clients

UI добавляет зависимость на `thelameres:txbox-payment-api` (версия уже управляется в `dependencyManagement` агрегатора) и `spring-boot-starter-restclient`. Регистрация — Spring Boot 4 HTTP Service Clients:

```java
@SpringBootApplication
@ImportHttpServices(group = "payment", types = { PaymentApi.class, AccountApi.class })
public class TxboxPaymentUiApplication { ... }
```

Конфигурация — properties группы `payment` (подтверждено docs.spring.io, rest-client reference: `spring.http.serviceclient.<group>`):

```properties
spring.http.serviceclient.payment.base-url=${PAYMENT_BASE_URL:http://localhost:8084}
spring.http.serviceclient.payment.connect-timeout=${UI_HTTP_CONNECT_TIMEOUT:2s}
spring.http.serviceclient.payment.read-timeout=${UI_HTTP_READ_TIMEOUT:5s}
```

- Группа одна (`payment`) на оба интерфейса — один и тот же сервис; типы перечисляются явно, чтобы `ReconciliationApi` (вне скоупа) не попал в регистрацию. Если компилятор не примет два типа в одной группе — fallback: повторяемые `@ImportHttpServices(group = "payment", types = PaymentApi.class)` и второй на `AccountApi` (аннотация repeatable, проверяется задачей каркаса).
- Альтернативы отклонены: ручной `HttpServiceProxyFactory`/`RestClient` — дублирование контракта и ручной wiring там, где Boot 4 даёт это из коробки (coffeeshop-дизайн прямо фиксирует: «Boot 4 `@ImportHttpServices` обязателен, Boot 3 registration не копируется»); локальные копии интерфейсов/DTO — потеря смысла контрактного модуля (в coffeeshop копии были вынужденными: контрактного модуля нет).
- Серверные аннотации на интерфейсах (`@Valid`, swagger `@Tag/@Operation`, `@ResponseStatus`) для клиентской прокси безвредны и не редактируются.

### D4. Структура UI: два маршрута, адаптер ошибок по образцу coffeeshop

Пакет `io.txbox.payment.ui`:

- `TxboxPaymentUiApplication` — точка входа + `@ImportHttpServices` (D3).
- `MainLayout` — навигация «Платежи» / «Счета» (Vaadin `AppLayout`), без авторизации.
- `PaymentsView` (`@Route("payments")`) — Grid по `PaymentApi.list()`: id, клиент, сумма/валюта, статус, причина отказа; выбор строки раскрывает детали (`sourceAccountId`, `recipientReference`, `history`, `providerPaymentId`, отметки времени). Форма создания платежа: `clientId`, `ComboBox` счёта-источника из `AccountApi.list()`, `amount`, валюта фиксирована `RUB`, `recipientReference`. Поля `Idempotency-Key` в форме нет: ключ генерируется UI (`UUID.randomUUID()`) автоматически при каждой отправке формы и передаётся заголовком `@RequestHeader("Idempotency-Key")` из `PaymentApi.create` (решение пользователя от 2026-12-17: один ключ на один клик «Создать» — защита от случайного двойного клика обеспечивается идемпотентностью сервера, а 409-конфликт по ключу пользователю недоступен).
- `AccountsView` (`@Route("accounts")`) — Grid по `AccountApi.list()`: accountId, тип, валюта, posted/reserved/available; форма создания счёта: `accountId`, тип (`CUSTOMER`/`CLEARING`), `postedBalance`.
- `PaymentUiClientException` + `UiClientAdapter` — копия coffeeshop-паттерна (≈50 строк): `RestClientResponseException` → `ProblemDetail.getDetail()` либо текст по HTTP-статусу, `ResourceAccessException` → «сервис недоступен», показ через `Notification.show(...)`. Обновление данных — при входе в раздел и по кнопке «Обновить», без push/polling.

Формы строятся через `FormLayout` + `Binder` с валидацией на стороне формы до отправки (skill `vaadin-form-layout` для кодера); `Binder` связывает только бизнес-поля формы — ключ идемпотентности в форму не входит и генерируется в момент submit вне `Binder`. Локальных DTO нет — вьюхи работают на record'ах `txbox-payment-api` напрямую (`PaymentResponse`, `AccountResponse`).

### D5. Конфигурация, порты и Compose

- `application.properties` модуля: `server.port=${SERVER_PORT:8086}` (свободный порт; 8084/8085 заняты, 8086 не конфликтует с coffeeshop `8083` и примерами), `vaadin.launch-browser=false`, три property из D3.
- `docker-compose.yml`: сервис `payment-ui` — `ports: "8086:8080"`, `SERVER_PORT: "8080"` (внутри сети все приложения на 8080, как в существующих сервисах), `PAYMENT_BASE_URL: http://payment-service:8080`, `depends_on: payment-service (condition: service_started)`. Сборка — существующий `docker/Dockerfile` c `MODULE_PATH: txbox-examples/txbox-payment-example/txbox-payment-ui`.
- `docker/Dockerfile` дополняется COPY-строками pom и src двух модулей — `txbox-payment-api` и `txbox-payment-ui` (требование Dockerfile: все дочерние pom реактора копируются до сборки графа). COPY `txbox-payment-api` закрывает латентную дыру: его pom/src не копировались, а `txbox-payment-service` уже зависит от него — Docker-сборка существующих сервисов падала бы на чистом окружении. Никаких новых Dockerfile/базовых образов: Node для frontend-сборки `prepare-frontend` устанавливает сам в `~/.vaadin` (проверено в sibling-дизайне); RUN-команда сборки использует cache mounts и для `/root/.m2`, и для `/root/.vaadin`.
- JKube/buildpacks-конфигурация из coffeeshop UI pom не копируется: у payment-примера нет Kubernetes-деплоя, только Compose.

### D6. Тесты и проверки

- Сборка: `mvn -pl txbox-examples/txbox-payment-example/txbox-payment-ui -am install` — компиляция + frontend production build; это основная автоматическая проверка модуля.
- Smoke-тест: `@SpringBootTest` `contextLoads()` (как `TxboxCoffeeshopUiServiceApplicationTests`) — поднимает контекст с регистрацией клиентов; Docker не нужен.
- Unit-тест адаптера ошибок: маппинг `RestClientResponseException` c `ProblemDetail`-телом и без него, и `ResourceAccessException` → ожидаемые тексты. Чистая логика без контекста и сети.
- Browserless-тесты Vaadin и Testcontainers-интеграция (UI + реальный payment-service) не добавляются: демо-UI без логики сложнее форм и списков; приёмка — ручные сценарии README против Compose.

`shortcut: UI не покрыт BrowserlessTest и end-to-end автотестом — при первом регрессе вьюх или переносе шаблона UI в прод добавить тесты по skill vaadin-browserless-testing.`

### D7. Java 25 и правила проекта

Код модуля — по skill `java-25-guideline-thelameres` (правило проекта): `var` внутри методов, Stream API вместо for/forEach, records для локальных вспомогательных структур (их почти нет — DTO берутся из `txbox-payment-api`), `switch`-паттерны там, где появляются ветвления (адаптер ошибок). Инварианты TxBox (inbox/outbox транзакции) на UI не распространяются: UI не содержит TxBox-кода.

## Risks / Trade-offs

- [Первая frontend-сборка требует Node 24/npm 11+ и сети] → официальный механизм автоустановки Node в `~/.vaadin`; README фиксирует требование, Docker кэширует `/root/.vaadin`.
- [Регистрация двух типов из внешнего jar в одной группе `@ImportHttpServices`] → явные `types`; задача каркаса проверяет компиляцией контекста smoke-теста; fallback описан в D3.
- [UI показывает устаревший статус между действиями пользователя] → принято осознанно (кофе-шопный компромисс): обновление по навигации/«Обновить»; README описывает демо-ритм.
- [Vaadin-бандл увеличивает jar и время сборки примера] → цена витрины; production build без vaadin-dev минимизирует артефакт.

## Migration Plan

Новый модуль добавляется в `<modules>` агрегатора — обратный шаг (удаление строки и каталога) полностью откатывает change. БД, схемы, Liquibase и данные payment-service не затрагиваются. Compose-сервис добавляется в общий файл и не влияет на существующие сервисы.

## Open Questions

Нет: версия Vaadin, порт и способ регистрации клиента зафиксированы выше; оставшиеся детали (разметка Grid'ов, тексты сообщений) — реализация в рамках спеки.
