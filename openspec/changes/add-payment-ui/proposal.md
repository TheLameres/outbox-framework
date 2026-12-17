# Proposal

## Why

`txbox-payment-example` управляется только через curl к REST эндпоинтам: чтобы провести демонстрационный платёж, открыть счёт и следить за статусами, нужен ручной REST-клиент и знания форматов `Idempotency-Key`/`ProblemDetail`. Витрина на Vaadin делает сценарии README (создание платежа, дожидание статусов, отказ провайдера, заведение счёта) доступными из браузера без инструментов, что соответствует демонстрационному назначению примера и повторяет подход `coffeeshop-demo-ui`.

## What Changes

- Добавить Maven-модуль `txbox-examples/txbox-payment-example/txbox-payment-ui` — один runnable Spring Boot-модуль без вложенного агрегатора — отдельным процессом со своим портом.
- UI-приложение на Vaadin Flow 25.3.7 (`vaadin-bom`, `vaadin-spring-boot-starter`, `vaadin-maven-plugin`, стандартная Lumo-тема без кастомизации) — вручную как Maven-модуль, не через start.vaadin.com.
- REST-клиент — по контрактным интерфейсам существующего модуля `txbox-payment-api` (`PaymentApi`, `AccountApi` с `@HttpExchange`) через Spring Boot 4 HTTP Service Clients (`@ImportHttpServices`, `spring-boot-starter-restclient`); base-url payment-service — property `spring.http.serviceclient.payment.base-url` c env-подстановкой.
- Экраны: список платежей со статусами и деталями (включая history), форма создания платежа по `CreatePaymentRequest` (ключ `Idempotency-Key` генерируется UI автоматически при каждой отправке, поле в форме отсутствует), список счетов с остатками, форма создания счёта по `CreateAccountRequest`.
- Ошибки HTTP-клиента (400/404/409/5xx, включая `ProblemDetail`) и недоступность сервиса показываются пользователю понятным сообщением (Notification/сообщение формы), без авторизации и логина (демо-пример, AGENTS §5).
- Добавить сервис `payment-ui` в `docker-compose.yml` примера (порт 8086, env base-url), переиспользуя общий `docker/Dockerfile` c `MODULE_PATH`; включить модуль в агрегатор `txbox-payment-example`.
- Обновить README примера (модуль UI, порты, как поднять); корневые README/AGENTS — строка в карте модулей примера платежа.

## Capabilities

### New Capabilities

- `payment-demo-ui`: Vaadin-витрина платежей и счетов примера — навигация, просмотр списков и статусов, формы создания платежа и счёта, обработка ошибок REST-клиента, запуск без авторизации и без доступа к БД/Kafka.

### Modified Capabilities

Нет. Поведение `payment-service`, `provider-simulator`, контрактного модуля `txbox-payment-api`, модулей фреймворка и других примеров не меняется.

## Impact

- Новый модуль `txbox-examples/txbox-payment-example/txbox-payment-ui` регистрируется в `<modules>` агрегатора `txbox-payment-example`; корневой реактор не меняется (UI тянется через `txbox-examples`).
- Зависимость UI на `txbox-payment-api` (уже в `dependencyManagement` агрегатора) и Vaadin/Vaadin-стартер; TxBox-стартеры, JPA, Kafka и PostgreSQL в UI не попадают.
- `docker-compose.yml` примера: новый сервис `payment-ui` на `8086:8080` с `PAYMENT_BASE_URL=http://payment-service:8080`; сборка через существующий `docker/Dockerfile` с `MODULE_PATH=.../txbox-payment-ui` — Dockerfile дополняется COPY-строками pom/src модуля `txbox-payment-api` (латентная дыра: `payment-service` уже зависит от него) и нового модуля.
- Документация: README примера (порты, запуск UI), корневой README и AGENTS.md — краткое упоминание UI-модуля в описании примера платежа.

## Out of Scope

- Reconciliation в UI: запуск сверки и просмотр результатов (`ReconciliationApi`) не экранируется в этом change.
- Авторизация, роли и логин: демонстрационный пример остаётся без security (AGENTS §5).
- Реалтайм-обновления (push/WebSocket/polling): данные обновляются по навигации и кнопке «Обновить», как в `coffeeshop-demo-ui`.
- Операции провайдера (succeed/reject симулятора на 8085): UI работает только с payment-service.
- Кастомная тема, полировка стилей и aura-theme: только стандартная Lumo.
- Мультивалютность и поля сверх `CreatePaymentRequest`/`CreateAccountRequest` (валюта фиксируется `RUB`).
