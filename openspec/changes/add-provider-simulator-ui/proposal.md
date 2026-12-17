# Proposal

## Why

Сценарий ручной приёмки UI в README примера платежа остаётся не полностью браузерным: для достижения статуса `COMPLETED` нужен единственный оставшийся curl-шаг — `POST /api/provider/payments/<paymentId>/succeed` к provider-simulator (`8085`). Раздел «Провайдер» в существующем UI закрывает этот шаг: демо-сценарий «создать счёт → платёж → успех или отказ провайдера → сверка статусов» выполняется в браузере (базовый happy path и отказ; сценарии idempotency/409/reconciliation остаются curl/REST), а данные провайдера (список операций, выписка) становятся видны рядом с данными payment-service.

## What Changes

- Добавить в существующий модуль `txbox-examples/txbox-payment-example/txbox-payment-ui` раздел «Провайдер» (`@Route("provider")`, пункт в `MainLayout`) — UI над REST provider-simulator.
- Grid операций провайдера по `ProviderPaymentApi.listPayments()`: `paymentId`, `providerPaymentId`, сумма/валюта, статус (`ACCEPTED`/`SUCCEEDED`/`REJECTED`), причина отказа, `acceptedAt`/`processedAt`.
- Кнопки на строку: «Успех» (`succeed(paymentId)`) и «Отказ» (`reject(paymentId, RejectPaymentRequest)` — причина обязательна, ≤500 символов, вводится в диалоге по `FormLayout`+`Binder`). После действия — перечитка списка; ошибки HTTP (404/409/5xx, `ProblemDetail`) — через существующий `UiClientAdapter`/`Notification`.
- Панель «Выписка» по `currentStatement()`: `statementId`, `generatedAt` и строки выписки (Grid по `ProviderStatementResponse.Line`); обновление при входе в раздел и по кнопке «Обновить», без push/polling — как в остальных разделах.
- Регистрация клиента: вторая группа `@ImportHttpServices(group = "provider", types = ProviderPaymentApi.class)` в `TxboxPaymentUiApplication`; зависимость на контрактный модуль `txbox-payment-provider-api` (версия уже в `dependencyManagement` агрегатора); properties `spring.http.serviceclient.provider.base-url=${PROVIDER_BASE_URL:http://localhost:8085}` + те же таймауты `UI_HTTP_CONNECT_TIMEOUT`/`UI_HTTP_READ_TIMEOUT`.
- `docker-compose.yml`: сервису `payment-ui` добавить env `PROVIDER_BASE_URL: http://provider-simulator:8080` и `depends_on: provider-simulator (service_started)`.
- README примера: убрать curl-шаг `succeed` из сценария ручной приёмки (демо становится полностью браузерным), обновить описание разделов UI; корневой README и AGENTS.md — кратко, если упомянут состав разделов UI.

## Capabilities

### New Capabilities

- `provider-simulator-ui`: раздел «Провайдер» витрины `txbox-payment-ui` — просмотр операций провайдера и выписки, действия «Успех»/«Отказ» через REST provider-simulator, обработка ошибок существующим адаптером, обновление только по явному действию.

### Modified Capabilities

Нет. Поведение `provider-simulator`, `payment-service`, контрактных модулей и фреймворка не меняется; разделы «Платежи» и «Счета» не затрагиваются.

## Impact

- Модуль `txbox-payment-ui` получает зависимость `thelameres:txbox-payment-provider-api` (без версии — управляется агрегатором) и одну новую вьюху `ProviderView`; других Java-изменений в примере нет.
- `docker-compose.yml`: только env и `depends_on` сервиса `payment-ui`; новые сервисы, порты и образы не добавляются (provider-simulator уже слушает `8085:8080`).
- `docker/Dockerfile` не меняется: pom и src модуля `txbox-payment-provider-api` уже копируются (строки 56, 80 — добавлены для сборки `payment-service`), новых COPY-строк не требуется.
- Документация: README примера (раздел UI, сценарий приёмки), корневой README (строка про разделы UI), AGENTS.md (§2 — только если состав разделов там упомянут; сейчас перечислены только модули — правка не требуется).

## Out of Scope

- Reconciliation в UI и любые экраны сверки (`ReconciliationApi`).
- Операции провайдера сверх контракта: автоматические сценарии, отложенные решения, retry-политики.
- Push/polling/realtime-обновления раздела «Провайдер».
- Авторизация и изменение REST-контракта `txbox-payment-provider-api`.
- Разделы «Платежи» и «Счета» (движение данных после succeed/reject пользователь видит там по кнопке «Обновить»).
