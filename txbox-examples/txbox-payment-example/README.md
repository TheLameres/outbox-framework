# txbox-payment-example — внешний платёж на TxBox

Сквозной демонстрационный пример проведения внешнего платежа через Transactional Outbox/Inbox:
идемпотентное создание, атомарный резерв RUB, ручное завершение у провайдера, сбалансированные
бухгалтерские проводки и сверка с выпиской. Модули фреймворка не изменяются.

## Архитектура и порты

| Компонент | Назначение | Порт хоста | База в PostgreSQL 17 |
|---|---|---|---|
| `txbox-payment-domain` | Event records (`@DomainEvent`) и `PaymentStatus` | — | — |
| `txbox-payment-provider-api` | HTTP-контракт провайдера (`@HttpExchange`-интерфейс и DTO) | — | — |
| `txbox-payment-api` | HTTP-контракт payment-service (`@HttpExchange`-интерфейсы, DTO, OpenAPI-аннотации) | — | — |
| `txbox-payment-service` | Платежи, счета, резерв, ledger, inbox ответов, сверка | `8084` | `payment` |
| `txbox-payment-provider-simulator` | Операции провайдера, ручной `succeed`/`reject`, выписка | `8085` | `payment_provider` |
| `txbox-payment-ui` | Vaadin-витрина «Платежи», «Счета» и «Провайдер» поверх REST payment-service и provider-simulator | `8086` | — |
| `kafka` (KRaft) | Топик `payment.events`, ключ записи = `paymentId` | `29093` (в сети `9092`) | — |
| `postgres` | Один инстанс, две независимые базы | `5436` (`payment`/`payment`) | — |

Общих JPA-сущностей и схем между приложениями нет: Liquibase каждого сервиса мигрирует только
свою базу (`ddl-auto=validate`). Демо-креды PostgreSQL: `payment` / `payment`.

```text
POST /api/payments → RESERVED + outbox(payment.execution-requested)
  → provider ACCEPTED → provider.payment-accepted → PROCESSING
  → provider succeed  → provider.payment-succeeded → списание резерва + ledger + COMPLETED
  → provider reject   → provider.payment-rejected  → снятие резерва + REJECTED
```

## Запуск

Из каталога примера (сборка идёт из корня репозитория через `docker/Dockerfile`):

```bash
docker compose up -d --build
docker compose logs -f payment-service
```

Полный сброс данных и повторное создание начальных счетов:

```bash
docker compose down -v
docker compose up -d --build
```

## Vaadin UI (`txbox-payment-ui`)

Браузерная витрина примера: разделы «Платежи» и «Счета» (`/payments`, `/accounts`) поверх REST
payment-service и раздел «Провайдер» (`/provider`) поверх REST provider-simulator — список операций
провайдера, его выписка и действия «Успех»/«Отказ» вместо curl-шагов. Всё это без своей БД, Kafka и
авторизации. Списки загружаются при входе в раздел и по кнопке «Обновить» — push и polling
отсутствуют.

- **В Compose** сервис `payment-ui` уже включён в `docker compose up -d --build` выше:
  UI открывается на `http://localhost:8086` (внутри сети обращается к `http://payment-service:8080`).
- **Локально** рядом с запущенным payment-service:

  ```bash
  mvn -pl txbox-examples/txbox-payment-example/txbox-payment-ui -am install
  PAYMENT_BASE_URL=http://localhost:8084 \
    java -jar txbox-examples/txbox-payment-example/txbox-payment-ui/target/app.jar
  ```

  либо `mvn -pl txbox-examples/txbox-payment-example/txbox-payment-ui spring-boot:run` с тем же env.
  Дефолты `PAYMENT_BASE_URL` — `http://localhost:8084`, `PROVIDER_BASE_URL` — `http://localhost:8085`.

Первая сборка frontend требует Node 24/npm 11+ и сети: Vaadin Maven plugin устанавливает Node
в `~/.vaadin` автоматически, Docker-сборка кэширует этот каталог.

## Создание счёта и начальные данные

При первом старте Liquibase создаёт тестовый RUB-счёт клиента и учётный счёт
`PROVIDER_CLEARING`; повторный запуск существующего volume счета не дублирует.
Дополнительный счёт можно открыть через REST (`POST /api/accounts`, идемпотентность
по строковому `accountId`; повтор — HTTP `409` без изменения существующего счёта):

```bash
curl -s -X POST "$PAY/api/accounts" \
  -H 'Content-Type: application/json' \
  -d '{"accountId":"acc-client-2","accountType":"CUSTOMER","currency":"RUB","postedBalance":"500.00"}'
```

Чтобы получить `accountId` и текущие остатки, выполните:

```bash
curl -s http://localhost:8084/api/accounts
```

Подставьте `accountId` клиентского RUB-счёта в `<ACCOUNT_ID>` ниже. В примерах расчётов
обозначим исходный остаток клиента как `P0`, а остаток `PROVIDER_CLEARING` — как `C0`.
Свежие счета с нулевым резервом получают после `docker compose down -v`.

## REST API

**Payment-service (`8084`):**

- `POST /api/payments` — создать платёж (заголовок `Idempotency-Key`, поля `clientId`,
  `sourceAccountId`, `amount`, `currency`, `recipientReference`);
- `GET /api/payments` — список платежей;
- `GET /api/payments/{id}` — платёж по ID;
- `GET /api/accounts` — счета и остатки (`postedBalance`, `reservedBalance`);
- `POST /api/accounts` — открыть счёт (`accountId`, `accountType` = `CUSTOMER`/`CLEARING`,
  `currency` = `RUB`, `postedBalance >= 0`); резерв всегда создаётся нулевым, повтор
  того же `accountId` — `409`;
- `POST /api/reconciliations/run` — запустить сверку с выпиской провайдера;
- `GET /api/reconciliations/{id}` — результат запуска сверки.

**Provider-simulator (`8085`):**

- `GET /api/provider/payments` — операции провайдера;
- `POST /api/provider/payments/{paymentId}/succeed` — завершить успехом (только из `ACCEPTED`);
- `POST /api/provider/payments/{paymentId}/reject` — отклонить с причиной (только из `ACCEPTED`);
- `GET /api/provider/statements/current` — текущая выписка.

Ошибки возвращаются как `ProblemDetail`: `400` — невалидный ввод, `404` — не найдено,
`409` — конфликт идемпотентности или статуса.

---

## Ручная приёмка (чек-лист, не автотесты)

Сценарии ниже выполняются вручную против запущенного Compose. Они **не заменяют**
интеграционные Testcontainers-тесты и сами по себе не являются заявленным автоматическим PASS.
Для удобства задайте базовые URL:

```bash
PAY=http://localhost:8084
PROVIDER=http://localhost:8085
```

### 1. Happy path: успешный платёж на 100 RUB

```bash
curl -s -X POST "$PAY/api/payments" \
  -H 'Content-Type: application/json' \
  -H 'Idempotency-Key: pay-demo-1' \
  -d '{"clientId":"demo-client","sourceAccountId":"<ACCOUNT_ID>","amount":"100.00","currency":"RUB","recipientReference":"INV-001"}'
```

1. Сразу после создания платёж в статусе `RESERVED`: `posted = P0`, `reserved = 100.00`
   (доступный остаток уменьшился на 100). В outbox атомарно записана команда провайдеру.
2. Дождаться обработки провайдером (обычно до нескольких секунд):

   ```bash
   curl -s "$PROVIDER/api/provider/payments"
   curl -s "$PAY/api/payments"
   ```

   У провайдера операция `ACCEPTED`, у payment-service платёж перешёл в `PROCESSING`
   (возможен пропуск наблюдаемого `PROCESSING`, если финал пришёл раньше accepted).
3. Подставить `<PAYMENT_ID>` из ответа и завершить платёж:

   ```bash
   curl -s -X POST "$PROVIDER/api/provider/payments/<PAYMENT_ID>/succeed"
   curl -s "$PAY/api/payments/<PAYMENT_ID>"
   curl -s "$PAY/api/accounts"
   ```

**Ожидается:** платёж `COMPLETED`; у клиента `posted = P0 - 100.00`, `reserved` вернулся
к исходному значению; у `PROVIDER_CLEARING` `posted = C0 + 100.00`. Создана ровно одна
ledger-транзакция с равными проводками `Dr CUSTOMER 100.00 / Cr PROVIDER_CLEARING 100.00`
(публичного REST для проводок нет, при необходимости запись видна в БД `payment`).

### 2. Повтор `Idempotency-Key` и конфликтующий запрос

Повторить запрос из п. 1 без изменений с тем же `Idempotency-Key: pay-demo-1`:

- **Ожидается:** тот же `id` (`<PAYMENT_ID>`), новый резерв и новое outbox-событие не создаются,
  остатки остаются `P0 - 100.00` / `C0 + 100.00`.

Повторить с тем же ключом, но другой суммой (`"amount":"150.00"`):

- **Ожидается:** HTTP `409` (`ProblemDetail`), исходный платёж и остатки не меняются.

### 3. Ручной повтор provider action и противоположный терминал

```bash
curl -s -i -X POST "$PROVIDER/api/provider/payments/<PAYMENT_ID>/succeed"
curl -s -i -X POST "$PROVIDER/api/provider/payments/<PAYMENT_ID>/reject" \
  -H 'Content-Type: application/json' \
  -d '{"reason":"late opposite decision"}'
```

**Ожидается:** повтор `succeed` по уже `SUCCEEDED`-операции — успешный no-op без повторной
публикации события и без изменения остатков. Попытка `reject` после `SUCCEEDED` — HTTP `409`,
статус `COMPLETED`, остатки и единственная ledger-транзакция сохраняются.

### 4. Отказ провайдера на 50 RUB

Создать платёж с ключом `pay-demo-2` на `50.00` RUB → дождаться `PROCESSING`
(`reserved` вырос на 50 относительно состояния после п. 1), затем:

```bash
curl -s -X POST "$PROVIDER/api/provider/payments/<PAYMENT_ID_2>/reject" \
  -H 'Content-Type: application/json' \
  -d '{"reason":"declined by demo issuer"}'
curl -s "$PAY/api/payments/<PAYMENT_ID_2>"
curl -s "$PAY/api/accounts"
```

**Ожидается:** платёж `REJECTED`; активный резерв освобождён ровно один раз (`reserved`
вернулся к baseline), `posted` клиента и `PROVIDER_CLEARING` не изменились, ledger-транзакция
не создана. Повторный `reject` — no-op, остаток повторно не увеличивается.

### 5. Недостаток средств

```bash
curl -s -X POST "$PAY/api/payments" \
  -H 'Content-Type: application/json' \
  -H 'Idempotency-Key: pay-demo-3' \
  -d '{"clientId":"demo-client","sourceAccountId":"<ACCOUNT_ID>","amount":"999999999.00","currency":"RUB","recipientReference":"INV-BIG"}'
```

**Ожидается:** платёж сохраняется сразу в `REJECTED` с причиной `INSUFFICIENT_FUNDS`;
команда провайдеру не публикуется (в `GET /api/provider/payments` такого `paymentId` нет),
`posted`/`reserved` не меняются.

### 6. Потерянный ответ провайдера и восстановление через сверку

Создать платёж `pay-demo-4` на `200.00` RUB и дождаться `PROCESSING`
(у клиента зарезервировано дополнительно 200.00). Далее имитируем недоступность брокера,
чтобы финальное событие не дошло по Kafka до сверки:

```bash
docker compose pause kafka
curl -s -X POST "$PROVIDER/api/provider/payments/<PAYMENT_ID_4>/succeed"
curl -s "$PROVIDER/api/provider/statements/current"
curl -s "$PAY/api/payments/<PAYMENT_ID_4>"
```

Снимите паузу (`docker compose unpause kafka`) ориентировочно в течение 30 секунд: иначе outbox
может исчерпать retries и уйти в `FAILED`; в этом случае пересоздайте демо через `docker compose down -v`.

**Промежуточное состояние:** провайдер уже `SUCCEEDED`, строка есть в выписке, а внутренний
платёж всё ещё `PROCESSING`, резерв 200.00 не списан (тайм-аут сам по себе платёж не отклоняет).
Запускаем сверку:

```bash
curl -s -X POST "$PAY/api/reconciliations/run"
curl -s "$PAY/api/reconciliations/<RECONCILIATION_RUN_ID>"
curl -s "$PAY/api/payments/<PAYMENT_ID_4>"
curl -s "$PAY/api/accounts"
```

**Ожидается:** выписка совпала по `paymentId` и сумме, сверка вызвала стандартное завершение —
платёж становится `COMPLETED`, списывается ровно 200.00 (`posted` уменьшается один раз),
создаётся одна сбалансированная ledger-транзакция. После возврата брокера:

```bash
docker compose unpause kafka
```

отложенное событие `provider.payment-succeeded` из outbox провайдера дойдёт до inbox,
но бизнес-guard терминального платежа обработает его как no-op: повторных проводок и
изменения остатков не будет.

---

## Ручная приёмка через UI (не автотесты)

Сценарий выполняется в браузере на `http://localhost:8086` и повторяет happy path, отказ
провайдера и выписку **целиком в браузере — без единого curl-запроса**. Это чек-лист ручной
приёмки: автоматическим PASS он не является. Глубокие случаи (конфликт идемпотентности,
повтор provider action, сверка, потерянный ответ) остаются в curl-сценариях выше.

1. **Создать счёт.** Раздел «Счета» → форма «Открыть счёт»: уникальный идентификатор, тип
   `CUSTOMER`, начальный остаток → «Создать счёт». Счёт появляется в списке; повтор того же
   идентификатора показывает сообщение о конфликте, существующий счёт не меняется.
2. **Создать платёж.** Раздел «Платежи» → «Создать платёж»: клиент, счёт-источник из списка,
   сумма в `RUB`, назначение → «Создать». `Idempotency-Key` генерируется автоматически при
   каждой отправке; платёж появляется в списке (статус `RESERVED`, затем `PROCESSING`).
3. **Дождаться финала кнопкой «Обновить».** Страница не обновляется сама. `REJECTED` с причиной
   достижим без провайдера: платёж на `999999999.00` отвергается недостатком средств.
4. **Завершить платёж у провайдера.** Раздел «Провайдер» → «Обновить»: список операций
   (статус `ACCEPTED`) и выписка провайдера. Кнопка «Успех» в строке операции переводит её в
   `SUCCEEDED`. Затем «Обновить» в «Платежах» — платёж `COMPLETED`, а в «Счетах» резерв списан,
   у `PROVIDER_CLEARING` остаток вырос. Повторное «Успех» по `SUCCEEDED`-операции — успешный
   no-op без изменения состояния.
5. **Отказать в платеже с причиной.** Создать второй платёж (например, на `50.00`), дождаться
   в «Провайдере» операции со статусом `ACCEPTED` → кнопка «Отказ» → ввести причину (обязательна,
   до 500 символов; пустая или слишком длинная диалогом не отправляется) → «Отказать». После
   «Обновить» в «Платежах» платёж `REJECTED` с введённой причиной, резерв освобождён.
6. **Просмотреть выписку.** Внизу раздела «Провайдера» — идентификатор и время генерации
   выписки, её строки показывают обе операции: завершённую успехом и отклонённую.
7. **Просмотреть детали и историю.** Выбрать строку платежа: диалог показывает счёт-источник,
   назначение, `providerPaymentId`, отметки времени и историю смены статусов.

---

## Ограничения примера

- Только валюта `RUB` с масштабом 2; конвертация, комиссии и овердрафт не моделируются.
- Только транспорт Kafka (общий топик `payment.events`); RabbitMQ-варианта нет.
- Возвраты (`reversal` / chargeback) после `COMPLETED` не реализованы и не имитируются сменой статуса.
- Автоматическое восстановление по выписке применяется только при совпадении идентификаторов,
  суммы и валюты; `MISSING_EXTERNAL`, `MISSING_INTERNAL`, расхождения сумм и конфликт терминалов
  остаются расхождениями для ручного разбора без автоматического списания или отказа.
- Демонстрационные креды (`payment`/`payment`) и открытые REST endpoints без аутентификации:
  production security, OAuth/mTLS и сетевые ограничения не предусмотрены.
- Гарантия — at-least-once доставка плюс идемпотентная бизнес-обработка, а не распределённая
  exactly-once транзакция между PostgreSQL и Kafka.
