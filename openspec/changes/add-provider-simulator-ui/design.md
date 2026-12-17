# Design

## Context

Модуль `txbox-payment-ui` (change `add-payment-ui`) уже даёт браузерную витрину: разделы «Платежи» и «Счета» через REST payment-service, адаптер ошибок `UiClientAdapter`, обновление по навигации/кнопке. Единственный не-браузерный шаг демо — операция провайдера: README требует `curl POST :8085/api/provider/payments/<id>/succeed` для достижения `COMPLETED`. Контракт провайдера уже вынесен в модуль `txbox-payment-provider-api` (`com.somecompany.payment.contract`: `@HttpExchange("/api/provider")`-интерфейс `ProviderPaymentApi` с `listPayments()`, `succeed(UUID)`, `reject(UUID, RejectPaymentRequest)`, `currentStatement()`; records `ProviderPaymentResponse` (paymentId, providerPaymentId, amount, currency, status, rejectionReason, acceptedAt, processedAt), `ProviderStatementResponse` (statementId, generatedAt, lines), `RejectPaymentRequest` (`@NotBlank @Size(max=500) reason`); enum `ProviderStatus`: ACCEPTED/SUCCEEDED/REJECTED). `docker/Dockerfile` уже копирует pom и src этого модуля. Compose-сервис провайдера называется `provider-simulator`, внутри сети слушает 8080.

Мотивация — см. proposal.md (Why); требования — см. specs/provider-simulator-ui/spec.md.

## Goals / Non-Goals

**Goals:**

- Браузерный демо-сценарий без curl для базового happy path и отказа: создание счёта → платёж → успех/отказ у провайдера → статусы; сценарии idempotency/409/reconciliation остаются curl/REST.
- Минимальный дифф в существующем модуле: одна вьюха, одна аннотация импорта, одна зависимость, две строки properties, env + `depends_on` в compose.

**Non-Goals:**

- Изменения `provider-simulator`, контракта, payment-service, разделов «Платежи»/«Счета» (статусы после succeed/reject пользователь видит там кнопкой «Обновить»).
- Reconciliation-экраны, realtime, авторизация.

## Decisions

### D1. Клиент — вторая HTTP-группа `provider` поверх контрактного `txbox-payment-provider-api`

UI добавляет зависимость `thelameres:txbox-payment-provider-api` (версия управляется `dependencyManagement` агрегатора) и вторую группу в `TxboxPaymentUiApplication`:

```java
@SpringBootApplication
@ImportHttpServices(group = "payment", types = {PaymentApi.class, AccountApi.class})
@ImportHttpServices(group = "provider", types = ProviderPaymentApi.class)
```

- Отдельная группа обязательна: у провайдера другой base-url и он может быть недоступен независимо от payment-service; одна группа с общим base-url работала бы только случайно.
- Группа `payment` не меняется — обратная совместимость локальных запусков с одним `PAYMENT_BASE_URL`.

Properties (по образцу существующих):

```properties
spring.http.serviceclient.provider.base-url=${PROVIDER_BASE_URL:http://localhost:8085}
spring.http.serviceclient.provider.connect-timeout=${UI_HTTP_CONNECT_TIMEOUT:2s}
spring.http.serviceclient.provider.read-timeout=${UI_HTTP_READ_TIMEOUT:5s}
```

Локальных копий интерфейсов и DTO нет — вьюха работает на record'ах контракта напрямую. Валидационные аннотации `RejectPaymentRequest` (`@NotBlank @Size(max=500)`) дублируются валидацией формы на клиенте (D3), сервер остаётся защитой.

### D2. Вьюха `ProviderView` (`@Route("provider")`), пункт «Провайдер» в `MainLayout`

Состав (Vaadin-компоненты, стандартная Lumo, как в соседних вьюхах):

- Заголовок + кнопка «Обновить»: перечитывает и список, и выписку. Загрузка — при входе в раздел.
- Grid операций по `listPayments()`: paymentId, providerPaymentId, сумма/валюта, статус (`ProviderStatus`), причина отказа, acceptedAt, processedAt; колоночные кнопки «Успех» и «Отказ».
  - «Успех» — `succeed(paymentId)` без подтверждения (действие демонстрационное, откат не предусмотрен контрактом; повтор по `SUCCEEDED` — успешный no-op по README).
  - «Отказ» — диалог с `FormLayout` + `Binder`: единственное поле «Причина» (`TextArea`, обязательное, ≤500 символов). Пустая причина не отправляется — ошибка валидации в поле.
  - После любого действия: перечитка списка и выписки; ошибка (404/409/5xx, `ProblemDetail`) — текст через `UiClientAdapter` в `Notification`, приложение остаётся работоспособным.
- Панель «Выписка» по `currentStatement()`: заголовок с `statementId`/`generatedAt`, Grid строк `Line` (paymentId, providerPaymentId, сумма/валюта, статус, processedAt).

Локальных DTO нет; никакой логики сложнее «вызвал → перечитал → показал ошибку адаптером» вьюха не содержит.

`shortcut: succeed без диалога подтверждения — демо-симулятор без откатов; добавить подтверждение, если провайдер получит разрушительные операции.`

### D3. Валидация причины отказа — только на форме

`Binder` с `asRequired` + `withValidator(длина ≤ 500)` блокирует отправку пустой/длинной причины до HTTP-запроса. Серверная 400 при обходе формы остаётся вне скоупа демо. Это единственная новая «логика» change — отдельный unit-тест не выделяем: валидация — стандартные декларативные средства Binder, покрытие — задача-проверка при кодировании (см. tasks 3.2), браузерная приёмка — сценарий README.

### D4. Compose и изоляция окружений

`docker-compose.yml`, сервис `payment-ui`: добавить `PROVIDER_BASE_URL: http://provider-simulator:8080` (внутри сети все приложения на 8080 — как существующий `PROVIDER_BASE_URL` payment-service) и `depends_on: provider-simulator (service_started)`. Существующий `depends_on: payment-service` сохраняется. Локальный запуск без провайдера: UI стартует и работает, раздел «Провайдер» показывает сообщение о недоступности через `UiClientAdapter` — деградация секции, не падение приложения.

### D5. Документация

- README примера: раздел «Vaadin UI» — добавить «Провайдер» в список разделов; сценарий ручной приёмки — заменить curl-шаг п.3 на «раздел "Провайдер" → кнопка "Успех"», добавить пункт проверки отказа с причиной и выписки; утверждение «демо выполняется целиком в браузере».
- Корневой README (строки 271–272 перечисляют разделы UI) — дополнить «Провайдер». AGENTS.md §2 перечисляет только модули без состава разделов — не меняется.

## Risks / Trade-offs

- [409 от succeed/reject вне `ACCEPTED` (операция уже завершена) или 404 по несуществующему `paymentId`] → показывается как понятное сообщение адаптера из `ProblemDetail`; UI не скрывает и не повторяет запрос. Демо-ритм README подсказывает брать строку в статусе `ACCEPTED`.
- [Провайдер недоступен, payment-service работает] → раздел показывает сообщение, остальные разделы работают (обратное тоже верно) — цена двух независимых base-url, она же даёт изоляцию сред.
- [Список провайдера и список платежей могут рассинхронизироваться между «Обновить»] → принятый coffeeshop-компромисс без push; пользователь обновляет разделы явно.
- [Кнопки на строках Grid] → официальные компоненты (`Button` в renderer); без кастомного JS.

## Migration Plan

Всё изменение — аддитивное внутри одного модуля. Обратный шаг: удалить `ProviderView`, пункт навигации, группу `provider` из аннотации, зависимость, три properties-строки, env/depends_on compose и правки README. Схем БД, контрактов и других сервисов не затрагивается.

## Open Questions

Нет: состав полей контракта, имя compose-сервиса и порт проверены по коду; остальные детали (подписи колонок, тексты диалога) — реализация в рамках спеки.
