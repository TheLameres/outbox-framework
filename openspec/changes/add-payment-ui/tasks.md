# Tasks

Примечание для кодера: Java-код писать по skill `java-25-guideline-thelameres` (var, Stream API, records, switch-паттерны); формы и layout'ы — по skill `vaadin-form-layout`; структуру и адаптер ошибок брать из `txbox-coffeeshop-example/txbox-coffeeshop-ui` (design D3–D4).

## 1. Каркас модуля и клиент payment-service

- [x] 1.1 Создать `txbox-examples/txbox-payment-example/txbox-payment-ui/pom.xml`: parent `txbox-payment-example`, `vaadin.version=25.3.7` + импорт `vaadin-bom`, зависимости `vaadin-spring-boot-starter`, `spring-boot-starter-restclient`, `txbox-payment-api` и `spring-boot-starter-test` (test); `spring-boot-maven-plugin` (`finalName=app`, repackage) и `vaadin-maven-plugin` (goal `build-frontend`) — по design D1–D2. Зарегистрировать модуль в `<modules>` агрегатора `txbox-payment-example`. Проверка: модуль числится в реакторе — `mvn -pl txbox-examples/txbox-payment-example/txbox-payment-ui -am validate` проходит; сборку и frontend-build модуль проверяет в 1.2, когда есть исходники.
- [x] 1.2 Создать `TxboxPaymentUiApplication` с `@ImportHttpServices(group = "payment", types = { PaymentApi.class, AccountApi.class })` (fallback — repeatable аннотации по design D3) и `application.properties`: `server.port=${SERVER_PORT:8086}`, `vaadin.launch-browser=false`, `spring.http.serviceclient.payment.base-url=${PAYMENT_BASE_URL:http://localhost:8084}` и таймауты `UI_HTTP_CONNECT_TIMEOUT`/`UI_HTTP_READ_TIMEOUT`. Проверка: `mvn -pl txbox-examples/txbox-payment-example/txbox-payment-ui -am install` проходит, включая production `build-frontend`.
- [x] 1.3 Добавить smoke-тест `TxboxPaymentUiApplicationTests` (`@SpringBootTest`, `contextLoads`) по образцу coffeeshop UI. Проверка: `mvn -pl txbox-examples/txbox-payment-example/txbox-payment-ui -am test` зелёный без Docker.

## 2. Адаптер ошибок REST-клиента

- [x] 2.1 Создать `PaymentUiClientException` и `UiClientAdapter` (пакет `io.txbox.payment.ui.client`) по coffeeshop-паттерну: `RestClientResponseException` → `ProblemDetail.getDetail()` либо текст по статусу (400/404/409/5xx), `ResourceAccessException` → сообщение о недоступности сервиса, показ через `Notification.show`. Проверка: unit-тест адаптера на `ProblemDetail`-тело, тело без `ProblemDetail` и сетевую ошибку — зелёный.

## 3. Раздел «Платежи»

- [x] 3.1 Создать `MainLayout` (навигация «Платежи»/«Счета», стандартная Lumo, без авторизации) и `PaymentsView` (`@Route("payments")`): Grid по `PaymentApi.list()` — id, клиент, сумма/валюта, статус, причина отказа; загрузка при входе и по кнопке «Обновить», без push/polling. Проверка: `mvn -pl txbox-examples/txbox-payment-example/txbox-payment-ui -am install` проходит; раздел доступен по кнопке навигации.
- [x] 3.2 Добавить детали выбранного платежа: счёт-источник, назначение, `history`, `providerPaymentId`, отметки времени. Проверка: сборка модуля зелёная; детали показываются для платежа со сменами статусов (ручной прогон против Compose — фиксируется в README-сценарии задачи 5.2).
- [x] 3.3 Добавить форму создания платежа: `clientId`, `ComboBox` счёта-источника из `AccountApi.list()`, `amount`, валюта фиксирована `RUB`, `recipientReference`; поля `Idempotency-Key` в форме нет — ключ генерируется UI (`UUID.randomUUID()`) при отправке и передаётся заголовком `@RequestHeader("Idempotency-Key")` из `PaymentApi.create`; валидация формы до отправки; ошибка создания — через `UiClientAdapter`. Проверка: сборка зелёная; форма не содержит поля `Idempotency-Key` и не отправляется с пустым клиентом/счётом или неположительной суммой, созданный платёж виден в списке.

## 4. Раздел «Счета»

- [x] 4.1 Создать `AccountsView` (`@Route("accounts")`): Grid по `AccountApi.list()` — accountId, тип, валюта, posted/reserved/available; кнопка «Обновить». Проверка: `mvn -pl txbox-examples/txbox-payment-example/txbox-payment-ui -am install` проходит.
- [x] 4.2 Добавить форму создания счёта: `accountId`, тип `CUSTOMER`/`CLEARING`, `postedBalance >= 0`, валюта `RUB` (только чтение); ошибка 409 повтора `accountId` — сообщение через адаптер, списки после успеха перечитываются. Проверка: сборка зелёная; повтор существующего `accountId` не меняет существующий счёт и показывает сообщение.

## 5. Инфраструктура и документация

- [x] 5.1 Дополнить `docker/Dockerfile`: COPY-строки pom и src модуля `txbox-payment-api` (латентная дыра Dockerfile — его pom/src не копируются, а `txbox-payment-service` уже зависит от него, сборка падает на чистом окружении) и нового модуля `txbox-payment-ui` (все дочерние pom реактора — до сборки графа); в RUN-команду сборки добавить `--mount=type=cache,target=/root/.vaadin` рядом с кэшем `/root/.m2`. Добавить в `docker-compose.yml` сервис `payment-ui`: порт `8086:8080`, `SERVER_PORT: "8080"`, `PAYMENT_BASE_URL: http://payment-service:8080`, `depends_on: payment-service` — через общий Dockerfile c `MODULE_PATH=txbox-examples/txbox-payment-example/txbox-payment-ui`. Проверка: `docker compose config` валиден; в `MODULE_PATH` указан существующий путь; Dockerfile покрывает pom+src всех модулей, входящих в `-am`-сборку каждого сервиса.
- [x] 5.2 Обновить README примера: таблица «Архитектура и порты» (+ `txbox-payment-ui` / `8086`), запуск UI (Compose и локально с `PAYMENT_BASE_URL`), сценарий ручной приёмки через UI (создание счёта, платёж до `COMPLETED`/`REJECTED`) с пометкой «не автотесты». Проверка: порты, имена сервисов и команды в README совпадают с фактическими; повтор сценария из README не требует curl.
- [x] 5.3 Обновить корневые README (карта модулей примера платежа, раздел про `txbox-payment-example`, команды тестов) и AGENTS.md (§2 карта модулей) — краткое упоминание UI-модуля. Проверка: README и AGENTS ссылаются на `txbox-payment-ui` с портом `8086`; описание не противоречит README примера.

## 6. Финальная интеграция

- [x] 6.1 Собрать пример целиком с тестами. Проверка: `mvn -pl txbox-examples/txbox-payment-example/txbox-payment-ui -am install` зелёный (включая тесты соседних модулей по зависимости); модули фреймворка не изменены (`git status` — только файлы примера, README/AGENTS, openspec).
- [x] 6.2 Compose-приёмка: `docker compose up -d --build` из каталога примера, UI открывается на `http://localhost:8086`, списки платежей/счетов заполнены, создание счёта и платежа проходят по сценарию README. Проверка: сценарий README 5.2 выполнен в браузере без ручных REST-запросов; при остановленном payment-service UI показывает сообщение о недоступности и остаётся работоспособным.

## Workflow follow-up

- Архивировать change после ревью (валидатор, `java-code-review`/`vaadin-usage-review` — по регламенту проекта) и синхронизировать спеку `payment-demo-ui` в main specs.
