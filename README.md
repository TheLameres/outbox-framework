# TxBox — Transactional Outbox/Inbox для Spring Boot

Фреймворк, который переносит паттерны **Transactional Outbox** и **Transactional Inbox** на уровень
переиспользуемой библиотеки для микросервисов на Spring Boot. Бизнес-код публикует и обрабатывает
события, не думая о доставке, дедупликации и согласованности между базой и брокером.

> Исследовательский проект. Цель — показать, как паттерны надёжной доставки сообщений
> оформляются в виде фреймворка, и обкатать их на примере.

---

## Зачем это нужно

Классическая проблема микросервисов: нужно **атомарно** изменить данные в своей базе и
отправить событие в брокер. Распределённой транзакции между PostgreSQL и Kafka нет, поэтому:

- если сначала писать в брокер, а потом в базу — при падении останется событие без данных;
- если наоборот — данные без события.

**Outbox** решает это так: событие пишется в ту же БД, в той же транзакции, что и бизнес-данные.
Отдельный поллер потом читает outbox-таблицу и публикует события в брокер.

**Inbox** — зеркальная половина на стороне потребителя: входящее сообщение сначала сохраняется
в inbox-таблицу (дедупликация), а бизнес-обработка и отметка «обработано» идут в одной транзакции.

Вместе это даёт **at-least-once доставку + идемпотентную обработку = effectively-once** эффект.

---

## Стек

| Компонент    | Версия                                 |
|--------------|----------------------------------------|
| Java         | 25                                     |
| Spring Boot  | 4.1.2                                  |
| Spring Kafka | 4.1.2                                  |
| Spring AMQP  | из BOM Spring Boot (RabbitMQ-транспорт) |
| Jackson      | 3.x (`tools.jackson`)                  |
| PostgreSQL   | 17 (`jsonb`, `FOR UPDATE SKIP LOCKED`) |
| Liquibase    | схема outbox/inbox                     |
| Сборка       | Maven, многомодульный реактор          |

---

## Структура модулей

```
outbox-framework (pom)
├── txbox-core            — модель сообщений (включая MessagePosition), @DomainEvent, DomainEventScanner,
│                           DestinationResolver, TxBoxHeaders (транспорт-нейтральные имена заголовков)
├── txbox-jpa             — общая JPA-база: AbstractMessageEntity, AbstractJpaMessageStore
├── txbox-kafka           — конвертеры Message ↔ Kafka ProducerRecord
├── txbox-rabbitmq        — конвертеры Message ↔ AMQP Message
│
├── txbox-producer (pom)  — ИСХОДЯЩАЯ сторона (outbox)
│   ├── txbox-producer-api               — OutboxStore, OutboxPublisher, PublishOutcome
│   ├── txbox-producer-jpa               — JpaOutboxStore, OutboxEventEntity
│   ├── txbox-producer-kafka             — KafkaOutboxPublisher
│   ├── txbox-producer-core-starter      — общая автоконфигурация: OutboxTemplate, OutboxPoller, maintenance, health, metrics
│   ├── txbox-producer-kafka-starter     — Kafka-автоконфигурация и properties (включает core starter)
│   ├── txbox-producer-rabbitmq          — RabbitMqOutboxPublisher (publisher confirms)
│   └── txbox-producer-rabbitmq-starter  — автоконфигурация RabbitMQ-продюсера (exchange, confirms)
│
├── txbox-consumer (pom)  — ВХОДЯЩАЯ сторона (inbox)
│   ├── txbox-consumer-api               — InboxStore, @InboxEventListener, @InboxEventHandler, ProcessingOutcome,
│   │                                      InboxEventDispatcher, ProcessingOutcomeClassifier, InboxConfiguration
│   ├── txbox-consumer-jpa               — JpaInboxStore, InboxMessageEntity, Liquibase-changelog inbox
│   ├── txbox-consumer-kafka             — InboxKafkaListener, KafkaInboxConfiguration
│   ├── txbox-consumer-core-starter      — общая автоконфигурация inbox (store, dispatcher, health, metrics)
│   ├── txbox-consumer-kafka-starter     — Kafka listener/container/registrar и properties (включает core starter)
│   ├── txbox-consumer-rabbitmq          — InboxRabbitListener
│   └── txbox-consumer-rabbitmq-starter  — автоконфигурация RabbitMQ-консьюмера (топология, retry, DLQ)
│
└── txbox-examples (pom)
    ├── txbox-full-example       — продюсер и консьюмер в одном процессе (демо механизма)
    ├── txbox-coffeeshop-example — распределённый пример: сага из трёх сервисов
    └── txbox-payment-example    — внешний платёж: резерв, ledger, provider-simulator, сверка и Vaadin UI
```

Сервис подключает ровно то, что нужно: `txbox-producer-kafka-starter`, `txbox-consumer-kafka-starter` или оба
(транспорт Kafka), либо `txbox-producer-rabbitmq-starter` / `txbox-consumer-rabbitmq-starter`
(транспорт RabbitMQ). Транспорты альтернативны: микс в одном сервисе не поддерживается.

---

## Как это работает

### Исходящая сторона (outbox)

```java

@DomainEvent(eventType = "order.placed")
public record OrderPlaced(UUID orderId, BigDecimal total, Instant placedAt) {
}

@Service
@RequiredArgsConstructor
public class OrderService {
    private final OrderRepository orders;
    private final OutboxTemplate outbox;

    @Transactional                                   // TX#1 — одна транзакция
    public void placeOrder(UUID id, BigDecimal total) {
        orders.save(new OrderEntity(id, total));     // бизнес-данные
        outbox.publish(                              // + запись в outbox-таблицу
                new OrderPlaced(id, total, Instant.now()),
                "Order",                                 // aggregateType
                id.toString());                          // aggregateId → ключ партиции Kafka
    }
}
```

Дальше работает `OutboxPoller` — три независимые транзакции, это осознанное решение:

1. **claim** (`REQUIRES_NEW`): захватывает пачку `PENDING` через `FOR UPDATE SKIP LOCKED`,
   помечает `IN_FLIGHT`. `SKIP LOCKED` позволяет запускать несколько поллеров без конкуренции.
2. **publish** (вне транзакции): публикует в Kafka, параллельно на виртуальных потоках.
   Ключ партиции = `aggregateId`, поэтому порядок событий одного агрегата сохраняется.
3. **applyOutcomes** (`REQUIRES_NEW`): по результату публикации — `PROCESSED`, назад в `PENDING`
   для повтора, либо `FAILED` после исчерпания попыток.

Плюс `OutboxMaintenance` по расписанию: `reclaimStale` возвращает зависшие `IN_FLIGHT`,
`purgeProcessed` чистит старые завершённые записи.

### Входящая сторона (inbox)

```java

@InboxEventListener(source = "Order")                // фильтр по aggregateType
@RequiredArgsConstructor
public class OrderInboxListener {

    private final InventoryService inventory;

    @InboxEventHandler(eventType = "order.placed")
    public void onPlaced(OrderPlaced event, InboundEventContext ctx) {
        inventory.reserve(event.orderId());
    }
}
```

`InboxKafkaListener` в одной транзакции: дедуплицирует → сохраняет в inbox (`RECEIVED`) →
`InboxEventDispatcher` находит обработчики по `(source, eventType)` и десериализует payload →
применяет исход.

Исход — sealed-тип `ProcessingOutcome`:

| Исход       | Offset                           | Статус в inbox                           |
|-------------|----------------------------------|------------------------------------------|
| `Success`   | commit                           | `PROCESSED`                              |
| `Skipped`   | commit                           | `SKIPPED` (дубликат или нет обработчика) |
| `Fatal`     | commit                           | `FAILED` (постоянная ошибка)             |
| `Retryable` | **исключение → перемотка назад** | остаётся `RECEIVED`, повтор              |

> **Важно про `@InboxEventHandler`:** метод обработчика не помечается `@Transactional`.
> Транзакцию уже открывает `InboxKafkaListener`, и обработчик исполняется внутри неё —
> `@Transactional` на методе создал бы вторую транзакционную границу и лишнюю проксификацию,
> нарушая семантику «обработка + отметка в inbox в одной транзакции».

> **Порядок вызова обработчиков** одного `(source, eventType)` задаётся Spring-аннотацией
> `@org.springframework.core.annotation.Order` на методе обработчика: меньшее значение —
> раньше. Метод без `@Order` получает `Ordered.LOWEST_PRECEDENCE` и выполняется последним.

### Доменные события

`@DomainEvent` помечает запись или класс как событие. `eventType` задаётся явно и едет в
заголовке `txbox-event-type`. Явное имя важно: при публикации в общий топик несколько сервисов
могут столкнуться короткими именами. `DomainEventScanner` на старте строит реестр
`eventType → Class<?>` по пакетам из `txbox.consumer.domain-event-base-packages`.

---

## Примеры

### txbox-full-example

Продюсер и консьюмер в одном процессе — демонстрация самого механизма. Заказ → `order.placed`
→ Kafka → inbox → смена статуса. REST на `/api/v1/orders`, запуск через Testcontainers.

### txbox-coffeeshop-example

Распределённая **сага-хореография** из трёх сервисов, каждый со своей базой, и отдельного Vaadin UI:

```text
order.placed → inventory: RESERVED → inventory.reserved → barista: QUEUED
бариста вручную: start → PREPARING → prepared → READY
                                     └ failed → order.cancelled → RELEASED
barista.drink-prepared → inventory: RESERVED → CONSUMED
order.cancelled        → inventory: RESERVED → RELEASED (только ещё активный резерв)
```

| Сервис | Пишет (outbox) | Читает (inbox) |
|---|---|---|
| `order-service` | `order.placed`, `order.cancelled` | `inventory.*`, `barista.*` |
| `inventory-service` | `inventory.reserved/rejected/released` | `order.*`, `barista.drink-prepared` |
| `barista-service` | `barista.drink-started/prepared/failed` | `inventory.reserved`, `order.cancelled` |

Каждый сервис держит **обе** стороны паттерна, но каждая транзакция локальна для своей БД.
Это и есть предмет исследования: outbox и inbox как строительные блоки распределённой саги
без оркестратора, центрального Saga State и распределённых транзакций.

#### Жизненный цикл, таймауты и поздние события

Успешный путь — `PLACED → CONFIRMED → PREPARING → READY`; `READY` терминален, выдачи,
`COMPLETED` и `order.completed` нет. Гость может отменить заказ в `PLACED`, `CONFIRMED` и
`PREPARING`, то есть до обработки `barista.drink-prepared`. После prepared, а также для
`READY/REJECTED/CANCELLED`, REST возвращает 409 и новой отмены не публикует.

Order хранит в PostgreSQL два абсолютных deadline. Первый валидный reserved переключает ожидание
со склада на бариста; начало приготовления **не продлевает** срок. Scheduler повторно проверяет
заказ под row lock и атомарно фиксирует `CANCELLED`/`TIMEOUT` и `order.cancelled`. Details различают
стадии `inventory` и `barista`. После рестарта отсчёт продолжается от сохранённого срока.

| YAML property | Env | Default |
|---|---|---|
| `coffeeshop.saga.inventory-timeout` | `COFFEESHOP_INVENTORY_TIMEOUT` | `2m` |
| `coffeeshop.saga.barista-timeout` | `COFFEESHOP_BARISTA_TIMEOUT` | `5m` |
| `coffeeshop.saga.timeout-check-interval` | `COFFEESHOP_TIMEOUT_CHECK_INTERVAL` | `1s` |

Глобальный порядок событий разных producer'ов не обещается. Ранний started в `PLACED` сворачивает
путь в `PREPARING` и запускает barista deadline; ранний prepared даёт `READY`; ранний failed —
`CANCELLED`/`PREPARATION_FAILED`. Поздние события не меняют терминальный заказ и не продлевают
сроки. В order победитель гонки фиксируется под блокировкой строки, а не сравнением часов сервисов.

#### Ручной бариста и компенсации склада

`inventory.reserved` создаёт только `QUEUED`-тикет. REST/UI-действия
`POST /api/barista/tickets/{orderId}/start`, `.../prepared` и `.../failed` с `{reason}`
выполняют допустимые переходы и публикуют started/prepared/failed; автоматического приготовления
и искусственной задержки нет. `order.cancelled` закрывает активный тикет либо создаёт
`CANCELLED`-tombstone, поэтому поздний reserved не воскрешает работу. Поддерживаемая демо-топология —
Kafka key=`orderId`, consumer `concurrency=1` и **одна реплика** barista; уникальность `order_id`
является второй защитой, а не retry-механизмом после unique violation.

Склад хранит локальные решения `REJECTED/CANCELLED`. Первый rejection записывается и публикуется
в одной TX; cancel-before-placed и повтор placed после rejection/release не создают новый резерв,
тикет или inventory-ответ. Prepared атомарно переводит весь набор `RESERVED → CONSUMED`, уменьшая
и `onHand`, и `reserved`; cancel меняет только `RESERVED → RELEASED` и возвращает лишь `reserved`.
Reservations и stock блокируются в одном порядке (заказ → коды stock по алфавиту). Если prepared
и cancelled приходят из разных producer'ов, допустим порядок-зависимый исход: prepared первым даёт
`CONSUMED`, cancelled первым — `RELEASED`; двойного изменения stock и остатка `RESERVED` после обоих нет.

Для демонстрации доступны `GET /api/inventory/reservations`, пополнение
`POST /api/inventory/stock/{code}/replenish` и коррекция `PUT /api/inventory/stock/{code}`.
Negative amount/onHand и `onHand < reserved` отклоняются. Ручных reserve/release/consume API нет.

#### Vaadin UI

Runnable module — только
`txbox-coffeeshop-ui/txbox-coffeeshop-admin-ui-service` (`target/app.jar`); aggregator имеет
`packaging=pom` и не является jar-app. Vaadin 25.3.7 собирается в production mode. Для frontend
нужны Node 24/npm 11+: Vaadin Maven plugin может автоматически установить Node в `~/.vaadin`,
поэтому первая сборка требует сети, а Dockerfile кэширует `/root/.vaadin`.

Одно приложение на `http://localhost:8083` содержит «Клиент», «Бариста» и «Склад» без login.
Разделы обращаются только к REST через Spring Boot HTTP Service Clients (`@HttpExchange` +
`@ImportHttpServices`), без Kafka/БД/TxBox dependencies. Данные загружаются при навигации и по
«Обновить»: push, polling и новые browser tests отсутствуют. Новых автоматических тестов саги,
browser/E2E и Kubernetes также нет; перечисленные ниже сценарии требуют ручной приёмки и не
заявляются как функциональный PASS.

### txbox-payment-example

Сквозной пример внешнего платежа с финансовыми инвариантами на тех же стартерах TxBox
без изменений фреймворка. Модули: `txbox-payment-domain` (event records),
`txbox-payment-provider-api` (HTTP-контракт провайдера),
`txbox-payment-api` (HTTP-контракт payment-service: `@HttpExchange`-интерфейсы, DTO, OpenAPI-аннотации),
`txbox-payment-service` (`8084`: идемпотентное создание по `Idempotency-Key`, атомарный резерв,
статусы `CREATED → RESERVED → PROCESSING → COMPLETED/REJECTED`, сбалансированные проводки и
сверка с выпиской), `txbox-payment-provider-simulator` (`8085`: операции по `paymentId`,
ручные `succeed`/`reject`, REST-выписка) и `txbox-payment-ui` (`8086`: Vaadin-витрина
«Платежи», «Счета» и «Провайдер» поверх REST payment-service и provider-simulator через
`txbox-payment-api`, без своей БД и Kafka).
Оба backend-приложения используют топик `payment.events`
с ключом `paymentId` и работают с двумя отдельными базами в одном PostgreSQL 17.

Ограничения примера: только `RUB` (масштаб 2), только Kafka, без возвратов (`reversal`),
демо-креды и открытые REST endpoints без production security. Подробные curl-сценарии
(happy path, reject, insufficient funds, повторы ключа и provider action, восстановление
потерянного ответа через сверку) и чек-лист ручной приёмки — в
[`txbox-examples/txbox-payment-example/README.md`](txbox-examples/txbox-payment-example/README.md).

---

## Сборка и запуск

### Требования

- JDK 25
- Maven 3.9+
- Docker (для интеграционных тестов на Testcontainers и для docker-compose кофейни)

### Сборка

```bash
mvn clean install                 # весь реактор с тестами
mvn clean install -DskipTests     # без тестов
```

Полная сборка именно example reactor, включая три сервиса и вложенный admin UI:

```bash
mvn -f txbox-examples/txbox-coffeeshop-example/pom.xml -DskipTests package
```

Не заменяйте её на `mvn -pl txbox-examples/txbox-coffeeshop-example -am ...`: такой `-pl`
выбирает aggregator parents, а не весь набор дочерних runnable modules.

Интеграционные тесты (`txbox-consumer-kafka-starter`, примеры) поднимают PostgreSQL и Kafka через
Testcontainers — нужен запущенный Docker.

### Кофейня в Docker Compose

Перед обновлённым демо удалите старые volumes: в них могут остаться удалённые статусы/события.
`down -v` намеренно стирает данные всех трёх баз.

```bash
cd txbox-examples/txbox-coffeeshop-example
docker compose down -v
docker compose up -d --build
```

Поднимаются Kafka (KRaft), три PostgreSQL, order/inventory/barista на портах 8080–8082 и UI на
`http://localhost:8083`. Для обычного happy path оставьте timeout defaults `2m/5m/1s`; Compose
пробрасывает shell overrides в order-service:

```bash
COFFEESHOP_INVENTORY_TIMEOUT=15s \
COFFEESHOP_BARISTA_TIMEOUT=20s \
COFFEESHOP_TIMEOUT_CHECK_INTERVAL=500ms \
docker compose up -d --build order-service
```

UI получает `ORDER_SERVICE_URL=http://order-service:8080`,
`INVENTORY_SERVICE_URL=http://inventory-service:8080` и
`BARISTA_SERVICE_URL=http://barista-service:8080`. Локальные defaults вне Compose —
`http://localhost:8080/8081/8082`; HTTP timeouts настраиваются `UI_HTTP_CONNECT_TIMEOUT=2s` и
`UI_HTTP_READ_TIMEOUT=5s`. Datasource/Kafka env UI не нужны. Пример REST-запроса без UI:

```bash
curl -X POST http://localhost:8080/api/orders \
  -H 'Content-Type: application/json' \
  -d '{"lines":[{"menuItemCode":"FLAT_WHITE","quantity":2}]}'
```

### Платежи в Docker Compose

Один PostgreSQL 17 с двумя базами (`payment` и `payment_provider`), один Kafka KRaft,
`payment-service` на `8084`, `provider-simulator` на `8085` и Vaadin UI `payment-ui` на
`8086` (`http://localhost:8086`). Порты `5436` (PostgreSQL)
и `29093` (Kafka с хоста) не пересекаются с compose кофейни.

```bash
cd txbox-examples/txbox-payment-example
docker compose up -d --build
curl -s http://localhost:8084/api/accounts
```

Сборка jar выполняется многостадийным `docker/Dockerfile` из корня репозитория. Полный
сброс демо-данных — `docker compose down -v`; UI доступен на `http://localhost:8086`,
команды curl и ожидаемые остатки по сценариям — в README примера.

### Ручная приёмка саги

Это чек-лист пользователя, а не выполненные автотесты. Перед каждым сценарием записывайте
`onHand/reserved/available` нужных ингредиентов; обновляйте разделы явно.

#### 1. Happy path до READY

- [ ] Оформить заказ в «Клиент»: после refresh видны ID, состав и `PLACED`, затем `CONFIRMED`.
- [ ] В «Склад» проверить `RESERVED`: `reserved` вырос, `onHand` не изменился. В «Бариста» тикет
  остаётся `QUEUED`, автоматического `READY` нет.
- [ ] Нажать «Начать»: тикет и заказ становятся `PREPARING`, отмена ещё доступна. Нажать «Готово»:
  тикет `PREPARED`, заказ терминальный `READY`, отмена/выдача/completed отсутствуют.
- [ ] Проверить `CONSUMED`: `onHand` и `reserved` уменьшились ровно на зарезервированные количества;
  повторный refresh ничего не меняет.

#### 2. Out-of-stock и rejected → replenish → placed

- [ ] Для ингредиента без активных резервов задать `onHand=0`. Отдельно проверить, что negative и
  `onHand < reserved` дают понятную 400-ошибку без изменений.
- [ ] Оформить заказ: клиент видит `REJECTED`/OUT_OF_STOCK, частичного резерва и активного тикета нет.
- [ ] Пополнить ингредиент положительным amount: доступный остаток восстановлен без события саги.
- [ ] Повторно ввести исходный `order.placed` с новым messageId по инструкции fault injection:
  сохранённое `REJECTED` блокирует новый резерв/тикет и новый inventory-ответ, stock не меняется,
  заказ остаётся `REJECTED`.

#### 3. Barista failure

- [ ] Получить `QUEUED`, нажать «Начать», затем «Ошибка» с непустой уникальной причиной.
- [ ] Проверить `FAILED` и причину у тикета, `CANCELLED` + `PREPARATION_FAILED` у заказа.
- [ ] Проверить `RELEASED`: `reserved` вернулся к исходному значению, `onHand` не вырос сверх исходного.
  Повторные refresh/действия не меняют терминальные состояния.

#### 4. Client cancellation

- [ ] Отменить заказ в `CONFIRMED`: заказ `CANCELLED`/`GUEST_REQUEST`, тикет `CANCELLED`, резервы
  `RELEASED`, stock исходный. Повторная отмена отклоняется без нового события.
- [ ] На новом заказе нажать «Начать» и отменить в `PREPARING` до prepared: UI/REST принимает отмену,
  активный тикет закрывается, резерв освобождается тем же compensation path, что timeout/failure.
- [ ] После prepared заказ `READY`: UI скрывает отмену, REST возвращает 409; `CONSUMED` и stock не
  меняются, новый `order.cancelled` не публикуется.

#### 5. Inventory timeout

- [ ] С короткими env остановить `inventory-service` и `barista-service`, оформить заказ и не дать
  ответа склада до срока. Проверить `CANCELLED` + `TIMEOUT` и details стадии inventory.
- [ ] Запустить сервисы: после обработки накопленных событий нет активного резерва/тикета, заказ не
  воскрешается, доступный остаток не увеличивается дважды.

#### 6. Barista timeout, включая PREPARING

- [ ] Оставить тикет `QUEUED` после `CONFIRMED` до срока: заказ `CANCELLED` + `TIMEOUT`/barista,
  тикет `CANCELLED`, резерв `RELEASED`.
- [ ] Повторить, нажав «Начать» без завершения: start не продлевает исходный deadline, отмена происходит
  по нему и закрывает `PREPARING`-тикет. Поздние действия по cancelled-тикету отклоняются.

#### 7. Restart с активными deadlines

- [ ] Inventory: при timeout 60s остановить inventory, оформить заказ и примерно через половину срока
  выполнить `docker compose restart order-service`. Отмена должна наступить около исходного deadline,
  а не через полные 60s после рестарта.
- [ ] Barista: получить `CONFIRMED` при timeout 60s, не завершать тикет и примерно через половину срока
  перезапустить order. Ожидается исходный срок и ровно одна компенсация; статус/причина доступны в UI.

#### 8. Keyed CLI fault injection и поздние события

Команда ниже задаёт одновременно headers, **ProducerRecord.key** и JSON value. Только headers
недостаточны: key=`orderId` нужен для partitioning и поддерживаемой последовательной обработки.

```bash
docker compose exec -T kafka /opt/kafka/bin/kafka-console-producer.sh \
  --bootstrap-server localhost:9092 --topic coffee.events --sync \
  --reader-property parse.key=true \
  --reader-property parse.headers=true \
  --reader-property 'key.separator=|' \
  --reader-property 'headers.delimiter=|' \
  --reader-property 'headers.separator=,' \
  --reader-property 'headers.key.separator=:'
```

Каждая stdin-строка имеет формат `headers|orderId|JSON`:

```text
txbox-message-id:<NEW_UUID>,txbox-event-type:<EVENT_TYPE>,txbox-aggregate-type:<AGGREGATE>,txbox-aggregate-id:<ORDER_ID>|<ORDER_ID>|<EVENT_JSON>
```

Замените все `<ORDER_ID>` одним реальным UUID: значение в `txbox-aggregate-id`, key и JSON `orderId`
обязано совпадать. `<AGGREGATE>` — `Order`, `Inventory` или `Barista` соответственно событию. Для
бизнес-повтора используйте новый валидный `<NEW_UUID>`, сохраняя orderId/payload. Timestamps — ISO-8601.
Например, prepared:

```text
txbox-message-id:<NEW_UUID>,txbox-event-type:barista.drink-prepared,txbox-aggregate-type:Barista,txbox-aggregate-id:<ORDER_ID>|<ORDER_ID>|{"orderId":"<ORDER_ID>","ticketNo":"manual-injection","preparedAt":"2026-12-03T12:00:00Z"}
```

Для полного `order.placed`/`inventory.reserved` удобно переиспользовать ранее наблюдавшийся валидный
payload с тем же orderId, меняя только messageId. Это CLI fault injection, не функция UI.

- [ ] **Cancelled до позднего placed:** для нового orderId ввести `order.cancelled`, затем валидный
  `order.placed`. Marker блокирует резерв и оба inventory-ответа; у бариста только tombstone, stock не меняется.
- [ ] **Cancelled до позднего reserved:** для реального отменённого заказа повторить cancelled, затем
  ввести reserved. Tombstone не активируется, события бариста не публикуются, order игнорирует ответ без retry.
- [ ] **Поздний placed после компенсации / reserved после timeout / prepared после отмены:** повторы с
  новыми messageId не создают резерв/тикет/deadline, не дают `READY` и не меняют terminal reason/stock.
- [ ] **Ранний prepared:** задержать reserved для order-service и доставить prepared первым. Order
  сворачивает путь в `READY`; поздний reserved его не меняет.
- [ ] **Rejected → replenish → placed:** выполнить регрессию из п.2 после первичной одной TX rejection.
- [ ] **Повторы:** cancelled после `RELEASED` не меняет stock и не требует второго released; prepared
  после `CONSUMED` не уменьшает stock повторно.
- [ ] **Обе последовательности consume/release:** на двух новых заказах ввести prepared→cancelled и
  cancelled→prepared. Первый допустимо завершается `CONSUMED`, второй `RELEASED`; после обоих событий
  нет `RESERVED`, stock соответствует ровно одному переходу и двойной компенсации нет.

#### 9. Поведение UI

- [ ] Изменить заказ через другой раздел: открытая страница без навигации/«Обновить» не меняется;
  после refresh изменение видно.
- [ ] Остановить бизнес-сервис и нажать refresh: видна понятная ошибка без JSON; после запуска повторный
  refresh восстанавливает работу. Нет push/poll, технических разделов, ручных reserve/release/consume,
  оплаты, выдачи и `COMPLETED`.

### OrbStack Kubernetes и единый Helm chart

Это второй, независимый от Compose демо-контур только для OrbStack. Нужны JDK 25, Maven 3.9+,
Docker CLI, `kubectl`, Helm и OrbStack. Выберите его Docker context **до** сборки images: OrbStack
Kubernetes видит локальные OCI images общего container engine, registry и push не нужны.

```bash
docker context use orbstack
orb start k8s
```

#### Сборка descriptors, images и application charts

Из корня репозитория выполните строго в порядке resource → build-image → helm → helm-lint:

```bash
ROOT_APPS=txbox-examples/txbox-coffeeshop-example/txbox-coffeeshop-services/txbox-coffeeshop-order-service,txbox-examples/txbox-coffeeshop-example/txbox-coffeeshop-services/txbox-coffeeshop-inventory-service,txbox-examples/txbox-coffeeshop-example/txbox-coffeeshop-services/txbox-coffeeshop-barista-service,txbox-examples/txbox-coffeeshop-example/txbox-coffeeshop-ui/txbox-coffeeshop-admin-ui-service
mvn -pl "${ROOT_APPS}" -am -DskipTests install

EXAMPLE=txbox-examples/txbox-coffeeshop-example
APPS=txbox-coffeeshop-services/txbox-coffeeshop-order-service,txbox-coffeeshop-services/txbox-coffeeshop-inventory-service,txbox-coffeeshop-services/txbox-coffeeshop-barista-service,txbox-coffeeshop-ui/txbox-coffeeshop-admin-ui-service

mvn -f "${EXAMPLE}/pom.xml" -pl "${APPS}" clean k8s:resource
mvn -f "${EXAMPLE}/pom.xml" -pl "${APPS}" spring-boot:build-image -DskipTests
mvn -f "${EXAMPLE}/pom.xml" -pl "${APPS}" k8s:helm
mvn -f "${EXAMPLE}/pom.xml" -pl "${APPS}" k8s:helm-lint
```

Первый `install` выбирает четыре runnable apps и их `-am`-зависимости, а не только aggregator
parents, и готовит reactor artifacts для direct goals. `clean k8s:resource` обязателен для JKube
1.20.0: он удаляет stale per-resource YAML предыдущего запуска перед новой генерацией. При любом
изменении resource config повторный chart pipeline начинайте заново с этого шага, а не запускайте
`k8s:helm` поверх старых descriptors. `build-image -DskipTests` не связывает образы с test discovery:
pre-existing UI `TestContainersConfiguration` иначе требует `PostgreSQLContainer` даже для сборки image.

JKube 1.20.0 создаёт только descriptors
и charts; images собирает Spring Boot Buildpacks с Java 25, pinned builder
`paketobuildpacks/builder-noble-java-tiny:0.0.227` и run image
`paketobuildpacks/ubuntu-noble-run-tiny:0.0.167`. `k8s:build`, `k8s:push`, JIB и registry не используются.
Локальные images: `coffeeshop/order-service`, `coffeeshop/inventory-service`,
`coffeeshop/barista-service`, `coffeeshop/coffeeshop-ui`, все с tag `0.0.1-SNAPSHOT` и
`imagePullPolicy=IfNotPresent`.

Auto `jkube-service` enricher исключён: каждый app использует ровно один explicit Service fragment
с заданным именем, selector, ports и, для UI, NodePort. Поэтому JKube не добавляет второй Service
по Spring application/project name; остальные enrichers остаются активны.

`k8s:helm` должен создать исходные dependencies umbrella по этим фактическим generated paths:

```text
txbox-coffeeshop-services/txbox-coffeeshop-order-service/target/jkube/helm/order-service/kubernetes
txbox-coffeeshop-services/txbox-coffeeshop-inventory-service/target/jkube/helm/inventory-service/kubernetes
txbox-coffeeshop-services/txbox-coffeeshop-barista-service/target/jkube/helm/barista-service/kubernetes
txbox-coffeeshop-ui/txbox-coffeeshop-admin-ui-service/target/jkube/helm/coffeeshop-ui/kubernetes
```

UI path ведёт именно во вложенный runnable admin module, не в aggregator. Generated `target/`,
umbrella `charts/` и `Chart.lock` не коммитятся.

#### Package, lint, template и install

Из каталога примера соберите self-contained `.tgz`; установка выполняется именно из архива и больше
не читает generated source subcharts:

```bash
cd "${EXAMPLE}"
helm dependency build deployment/helm/coffeeshop
helm lint deployment/helm/coffeeshop
helm package deployment/helm/coffeeshop --destination target/helm
helm template coffeeshop target/helm/coffeeshop-0.0.1-SNAPSHOT.tgz --namespace coffeeshop-demo
```

Проверенный build/static Helm результат этой ревизии: self-contained
`target/helm/coffeeshop-0.0.1-SNAPSHOT.tgz`, 15 rendered resources и ровно 6 Services —
`order-service`, `inventory-service`, `barista-service`, `coffeeshop-ui`, `kafka`, `postgresql`.
Это **не runtime/Kubernetes install PASS**: установку и сценарии ниже пользователь выполняет вручную:

```bash
helm install coffeeshop target/helm/coffeeshop-0.0.1-SNAPSHOT.tgz \
  --namespace coffeeshop-demo --create-namespace
```

Source values — `deployment/helm/coffeeshop/values.yaml`: четыре image/repository/tag/pullPolicy,
resources и replicas приложений, внутренние REST URLs/UI timeouts, оба saga timeout и check interval,
Kafka topic/partitions/RF, demo PostgreSQL credentials и PVC size. Например, короткие сроки можно
задать при install через `--set order-service.saga.inventoryTimeout=15s` и
`--set order-service.saga.baristaTimeout=20s`. Это demo values/Secret, не external secrets или
production-конфигурация.

Дождитесь инициализации и Ready workloads:

```bash
kubectl -n coffeeshop-demo wait --for=condition=complete job/kafka-topic-init --timeout=10m
kubectl -n coffeeshop-demo wait --for=jsonpath='{.status.readyReplicas}'=1 statefulset/postgresql --timeout=10m
kubectl -n coffeeshop-demo wait --for=condition=Available \
  deployment/order-service deployment/inventory-service deployment/barista-service \
  deployment/coffeeshop-ui deployment/kafka --timeout=10m
kubectl -n coffeeshop-demo get pods,services,pvc
```

Ожидаются четыре application pods, `kafka`, `postgresql-0`, завершённый `kafka-topic-init`, шесть
Services (три business ClusterIP, UI NodePort, Kafka и PostgreSQL) и один PVC PostgreSQL. InitContainers
выполняют один `pg_isready`/`kafka-topics --describe`; Kubernetes backoff повторяет их без shell-loop
и `sleep`. В одном PostgreSQL instance init SQL создаёт `coffeeshop_order`, `coffeeshop_inventory`,
`coffeeshop_barista`; Liquibase каждого приложения работает только в своей БД.

#### Ручная приёмка Kubernetes

- [ ] Убедиться, что собраны четыре local non-latest image и `.tgz`, а lint/template не содержат
  registry, Ingress, operators или второй PostgreSQL/Kafka. Эти статические команды не являются E2E PASS.
- [ ] Открыть `http://localhost:30083` без port-forward/Ingress. Выполнить Vaadin happy path до `READY`
  и отдельно отмену в `PREPARING` до prepared: успех даёт `CONSUMED`, отмена `RELEASED`, повторная
  компенсация не меняет stock.
- [ ] Создать заказ с активным barista deadline и не завершать тикет. Удалить текущий order pod:
  `kubectl -n coffeeshop-demo delete pod -l app.kubernetes.io/name=order-service`. После replacement
  должен сработать исходный persisted deadline без нового полного интервала, заказ остаётся
  `CANCELLED`/`TIMEOUT`, компенсация одна.
- [ ] После созданного заказа выполнить `kubectl -n coffeeshop-demo delete pod postgresql-0`, дождаться
  replacement и refresh UI. Прежний PVC сохраняет заказ/тикет/резерв и три базы; init не стирает данные.
- [ ] Kafka использует `emptyDir`: пересоздание брокера теряет records/offsets/topic. Не считать это
  persistence-проверкой. После потери broker data выполнить полный destructive reset namespace,
  повторный install, дождаться нового topic Job и Ready pods, затем начать демо с чистого состояния.

Полный uninstall намеренно удаляет demo PVC и данные; `helm uninstall` без удаления namespace/PVC
полным стиранием данных не считается:

```bash
helm uninstall coffeeshop -n coffeeshop-demo
kubectl delete namespace coffeeshop-demo
```

Для чистого повторного install используйте те же две команды перед установкой. Ограничения демо:
одна реплика/`concurrency=1` barista, отсутствие retention для decisions/тикетов/резервов, открытый UI
и demo credentials, Kafka без persistence, только OrbStack values. HA/backups/operators/autoscaling/
NetworkPolicy/PDB/monitoring/external secrets и production hardening сознательно не добавляются.

---

## Конфигурация

### Продюсер (`txbox.producer.*`)

Для Kafka подключается `txbox-producer-kafka-starter`; `txbox-producer-core-starter` приходит
транзитивно и отдельно нужен только для собственного транспорта:

```xml
<dependency>
    <groupId>thelameres</groupId>
    <artifactId>txbox-producer-kafka-starter</artifactId>
    <version>0.0.1-SNAPSHOT</version>
</dependency>
```

**Миграция:** замените `txbox-producer-starter` на `txbox-producer-kafka-starter`. Kafka-properties
перенесены из `OutboxProperties.Kafka` в `KafkaOutboxProperties`; YAML-ключи `txbox.producer.kafka.*`
и их дефолты не изменились.

```yaml
txbox:
  producer:
    enabled: true
    polling:
      interval: 1s            # период поллера
      batch-size: 100         # размер пачки claim
      virtual-threads: true   # параллельная публикация на виртуальных потоках
      concurrency: 64
      in-flight-timeout: 5m   # через сколько зависший IN_FLIGHT вернуть в PENDING
    retry:
      max-attempts: 5
      send-timeout: 10s
    maintenance:
      retention: 7d           # сколько хранить завершённые записи
      interval: 1h
    kafka:
      routing: FIXED          # SUFFIX | FIXED | BY_EVENT_TYPE
      fixed-topic: domain.events
```

Маршрутизация (`DestinationResolver`):

- `SUFFIX` — `aggregateType` + суффикс: `Order` → `order-events`;
- `FIXED` — все события в один топик;
- `BY_EVENT_TYPE` — явная карта `eventType → топик`.

### Консьюмер (`txbox.consumer.*`)

Для Kafka подключается `txbox-consumer-kafka-starter`; `txbox-consumer-core-starter` приходит
транзитивно. Общие `InboxProperties` содержат JPA и пакеты сканирования, а
`KafkaInboxProperties` — секцию `txbox.consumer.kafka`.

```xml
<dependency>
    <groupId>thelameres</groupId>
    <artifactId>txbox-consumer-kafka-starter</artifactId>
    <version>0.0.1-SNAPSHOT</version>
</dependency>
```

**Миграция:** замените `txbox-consumer-starter` на `txbox-consumer-kafka-starter`.
Внешние YAML-ключи `txbox.consumer.*` и их дефолты не изменились.

```yaml
txbox:
  consumer:
    kafka:
      topic: domain.events
      group-id: my-service
      concurrency: 1
      poll-timeout-ms: 3000
    domain-event-base-packages:
      - com.example.events       # где сканировать @DomainEvent
```

### Продюсер RabbitMQ (`txbox.producer.rabbitmq.*`)

```yaml
txbox:
  producer:
    rabbitmq:
      exchange: txbox.events    # общий topic-exchange
      routing-key: domain.events # = имя очереди консьюмера
      confirm-timeout: 10s      # ожидание publisher confirm от брокера
```

Стартер включает publisher confirms (`ConfirmType.CORRELATED`), декларирует exchange
и регистрирует `RabbitMqOutboxPublisher` вместо Kafka-публикатора. `OutboxPoller`
не меняется: те же три транзакции, nack/таймаут → повтор, ошибки сериализации → `FAILED`.
Общие outbox-бины поставляет `txbox-producer-core-starter`; Kafka dependencies не подключаются.

### Консьюмер RabbitMQ (`txbox.consumer.rabbitmq.*`)

Общие store, dispatcher, health, metrics и entity/repository registration поставляет
`txbox-consumer-core-starter`; Kafka dependencies и Kafka listener не подключаются.

```yaml
txbox:
  consumer:
    rabbitmq:
      queue: domain.events      # имя очереди = routing key
      exchange: txbox.events
      dead-letter-exchange: txbox.dlx
      retry:
        max-attempts: 5
        initial-interval: 1s
        multiplier: 2.0
        max-interval: 30s
    domain-event-base-packages:
      - com.example.events
```

**Миграция:** недокументированный ключ `txbox.consumer.rabbitmq.domain-event-base-packages`
удалён. Перенесите его значение в общий `txbox.consumer.domain-event-base-packages`;
queue/exchange/DLX/retry keys не изменились.

Стартер декларирует топологию: основную очередь (с `x-dead-letter-exchange` и
`x-single-active-consumer`), DLX `txbox.dlx` и DLQ `<очередь>.dlq`. `InboxRabbitListener`
зеркалит семантику Kafka-пути в одной транзакции (дедуп по `messageId` → save →
dispatch → applyOutcome): `Success`/`Skipped` → ack, `Fatal` → `FAILED` в inbox +
reject без requeue → DLQ (без retry), `Retryable` → откат транзакции и повтор через
retry-интерцептор, после исчерпания попыток — reject без requeue → DLQ.

---

## Жизненный цикл сообщения

```
PENDING ──poller claim──▶ IN_FLIGHT ──publish ok──▶ PROCESSED
   ▲                          │
   └────── retry (applyOutcomes) ──── publish fail
                              │
                              └── attempts exhausted ──▶ FAILED

inbox: RECEIVED ──handler ok──▶ PROCESSED
                 ──duplicate──▶ SKIPPED
                 ──fatal──────▶ FAILED
                 ──retryable──▶ (остаётся RECEIVED, повтор)
```

---

## Гарантии и ограничения

**Гарантии:**

- атомарность бизнес-данных и события (одна локальная транзакция);
- at-least-once доставка от outbox до inbox;
- дедупликация inbox по `messageId`; в Kafka — дополнительно по `(partition, offset)`;
- в Kafka — порядок событий одного агрегата (ключ партиции = `aggregateId`).

**Ограничения (текущее состояние):**

- транспорты: Kafka и RabbitMQ (альтернативно, микс в одном сервисе не поддерживается);
- хранилище только PostgreSQL (`jsonb`, `SKIP LOCKED`);
- в RabbitMQ нет гарантии порядка событий одного агрегата: очередь с
  `x-single-active-consumer` даёт последовательную обработку одним консьюмером,
  но партиционирования как в Kafka нет;
- retry в RabbitMQ — в памяти консьюмера (без per-message TTL retry-очередей):
  «отравленное» сообщение блокирует очередь до исчерпания попыток, затем уходит в DLQ;
- `x-single-active-consumer` ограничивает пропускную способность одной очереди
  одним активным консьюмером;
- DLQ для `Fatal`-исходов автоматически настраивается только в RabbitMQ-стартере
  (в Kafka — через error handler, из коробки не конфигурируется).

---

## Тесты

- **Юнит** (`txbox-consumer-api`): диспетчеризация, классификация исходов; (`txbox-consumer-kafka`) — поведение listener'а.
- **Контрактные** (`txbox-coffeeshop-domain`): события переживают JSON-раундтрип и находятся
  сканером по тем же `eventType`, что уезжают в Kafka.
- **Интеграционные** (`txbox-consumer-kafka-starter`, `IntegrationRetryableTest`): реальные Kafka +
  PostgreSQL через Testcontainers, сквозной сценарий «временная ошибка → повтор → успех».
- **Интеграционные RabbitMQ** (`txbox-consumer-rabbitmq-starter`, `RabbitMqIntegrationTest`):
  реальные RabbitMQ + PostgreSQL, сквозной publish → consume, дедуп по `messageId`,
  Retryable → DLQ после исчерпания попыток, Fatal → DLQ без повторов.
- **Пример платежа** (`txbox-payment-*`): JSON/реестр событий, идемпотентность и конкурентный
  резерв, дедупликация у провайдера, единственная сбалансированная проводка и восстановление
  через сверку на Testcontainers (PostgreSQL + Kafka); UI — smoke-тест контекста и unit-тест
  адаптера ошибок (Docker не нужен).

```bash
mvn -pl txbox-consumer/txbox-consumer-kafka-starter -am test      # Kafka, нужен Docker
mvn -pl txbox-consumer/txbox-consumer-rabbitmq-starter -am test   # RabbitMQ, нужен Docker
mvn -pl txbox-examples/txbox-payment-example/txbox-payment-domain -am test
mvn -pl txbox-examples/txbox-payment-example/txbox-payment-service -am test             # нужен Docker
mvn -pl txbox-examples/txbox-payment-example/txbox-payment-provider-simulator -am test  # нужен Docker
mvn -pl txbox-examples/txbox-payment-example/txbox-payment-ui -am test                  # smoke UI, без Docker
```

---

## Структура пакетов

Корневой namespace фреймворка — `io.txbox`. Примеры живут отдельно:
`com.somecompany.examples` (full-example), `io.coffeeshop` (кофейня) и
`com.somecompany.payment` / `io.txbox.payment` (пример платежа).
