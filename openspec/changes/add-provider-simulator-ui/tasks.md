# Tasks

Примечание для кодера: Java-код писать по skill `java-25-guideline-thelameres` (var, Stream API, switch-паттерны); вьюху и диалог — по образцу `PaymentsView`/`AccountsView` и skill `vaadin-form-layout`; только официальные Vaadin-компоненты, стандартная Lumo.

## 1. Клиент provider-simulator

- [ ] 1.1 Добавить зависимость `thelameres:txbox-payment-provider-api` в `txbox-payment-ui/pom.xml` (версия — из `dependencyManagement` агрегатора) и вторую группу `@ImportHttpServices(group = "provider", types = ProviderPaymentApi.class)` в `TxboxPaymentUiApplication`; в `application.properties` добавить `spring.http.serviceclient.provider.base-url=${PROVIDER_BASE_URL:http://localhost:8085}` и таймауты `UI_HTTP_CONNECT_TIMEOUT`/`UI_HTTP_READ_TIMEOUT` (по образцу группы `payment`). Проверка: `mvn -pl txbox-examples/txbox-payment-example/txbox-payment-ui -am install` зелёный; существующий smoke-тест `contextLoads` поднимает контекст с обеими группами.
- [ ] 1.2 Обновить smoke-тест только если появляются новые бины/логика, требующие контекста (вьюха в контексте не нуждается — отдельного теста не добавлять). Проверка: `mvn -pl txbox-examples/txbox-payment-example/txbox-payment-ui -am test` зелёный без Docker.

## 2. Раздел «Провайдер»

- [ ] 2.1 Создать `ProviderView` (`@Route("provider")`, пакет `io.txbox.payment.ui`): Grid по `listPayments()` — paymentId, providerPaymentId, сумма/валюта, статус `ProviderStatus`, причина отказа, acceptedAt/processedAt; панель выписки по `currentStatement()` (statementId, generatedAt, Grid строк `Line`); кнопка «Обновить» перечитывает и то, и другое; загрузка при входе в раздел; ошибки — через `UiClientAdapter`. Добавить пункт «Провайдер» в `MainLayout` (`nav.addItem(new SideNavItem("Провайдер", "provider"))`). Проверка: сборка модуля зелёная; раздел доступен по навигации и показывает данные при запущенном Compose.
- [ ] 2.2 Добавить колоночные кнопки: «Успех» → `succeed(paymentId)` без диалога (откат не предусмотрен контрактом); «Отказ» → диалог с `FormLayout`+`Binder` (единственное поле «Причина», `TextArea`, обязательное, ≤500 символов — как `@NotBlank @Size(max=500)` в `RejectPaymentRequest`) → `reject(paymentId, new RejectPaymentRequest(reason))`. После успешного действия — перечитка списка и выписки. В код `ProviderView` включить `shortcut:`-комментарий из design D2 (про «Успех» без диалога подтверждения). Проверка: сборка зелёная; при запуске против Compose успех переводит операцию в `SUCCEEDED`, отказ — в `REJECTED` с введённой причиной.
- [ ] 2.3 Unit-тест только если появилась нетривиальная логика вне стандартных средств Binder/Grid (валидация причины — декларативная, тестом не покрывать; см. design D3). Проверка: решения зафиксировано в PR-описании кодера; при наличии новой логики — тест зелёный.

## 3. Compose и документация

- [ ] 3.1 В `docker-compose.yml` сервиса `payment-ui` добавить `PROVIDER_BASE_URL: http://provider-simulator:8080` и `depends_on: provider-simulator (condition: service_started)` (существующий `depends_on: payment-service` сохранить). Проверка: `docker compose config` валиден; имена сервисов совпадают с фактическими.
- [ ] 3.2 Обновить README примера: раздел «Vaadin UI» — добавить раздел «Провайдер» в перечень; сценарий ручной приёмки — заменить curl-шаг succeed (п.3) на действие в разделе «Провайдер», добавить пункты отказа с причиной и просмотра выписки; заявить полное отсутствие curl в сценарии приёмки. Проверка: сценарий README воспроизводится в браузере без единого REST-запроса руками; порты/имена совпадают с фактическими.
- [ ] 3.3 Обновить корневой README (строка с перечнем разделов `txbox-payment-ui`, ~271–272) — добавить «Провайдер». AGENTS.md не меняется (перечисляет модули, не разделы; проверь и подтвердить в отчёте кодера). Проверка: корневой README не противоречит README примера.

## 4. Финальная интеграция

- [ ] 4.1 `mvn -pl txbox-examples/txbox-payment-example/txbox-payment-ui -am install` зелёный (тесты соседних модулей включены); `git status` — только файлы `txbox-payment-ui`, `docker-compose.yml`, README, openspec.
- [ ] 4.2 Compose-приёмка: `docker compose up -d --build` из каталога примера; на `http://localhost:8086` выполнить сценарий README целиком в браузере: счёт → платёж → «Успех» в «Провайдере» → `COMPLETED` в «Платежах» → второй платёж → «Отказ» с причиной → `REJECTED` → выписка показывает обе строки; при остановленном provider-simulator раздел «Провайдер» показывает сообщение о недоступности, остальные разделы работают.

## Workflow follow-up

- Архивировать change после ревью (валидатор, `java-code-review`/`vaadin-usage-review` — по регламенту проекта) и синхронизировать спеку `provider-simulator-ui` в main specs.
