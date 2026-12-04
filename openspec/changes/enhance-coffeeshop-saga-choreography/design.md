# Design

## Context

Мотивация и границы — в `proposal.md`; наблюдаемые контракты — в трёх delta specs. Сага уже разнесена по order/inventory/barista с независимыми PostgreSQL и общим Kafka-топиком. Переиспользуются итоговые artifacts `txbox-producer-kafka-starter` и `txbox-consumer-kafka-starter`; Java packages общих API сохранены, поэтому текущие `OutboxTemplate` и annotations не требуют миграции. Kubernetes-источников в примере пока нет; OrbStack является единственной целевой Kubernetes-средой этой ревизии.

Текущие точки изменения подтверждены кодом:

- `OrderService` уже атомарно пишет заказ/отмену и outbox, но не хранит deadlines; repository не блокирует заказ при переходах.
- `OrderStatus` разрешает `READY → CANCELLED/COMPLETED`; `OrderCompleted` существует только как неиспользуемый контракт примера.
- `BaristaService.prepare()` сразу переводит новый тикет в `PREPARED`; `TicketEntity` уже имеет `QUEUED/PREPARING`, `startedAt`, `preparedAt` и уникальный `orderId`.
- `StockLevel.consume()` и `ReservationEntity.CONSUMED` уже существуют, но не вызываются; release фильтрует `RESERVED`, однако нет listener'а склада на `barista.drink-prepared` и нет marker'а для cancel-before-placed.
- REST уже даёт CRUD-основу заказов и read-only списки stock/tickets. Уже существуют aggregator `txbox-coffeeshop-ui` и runnable `txbox-coffeeshop-admin-ui-service` со skeleton `MainLayout`, `RootView`, `TxboxCoffeeshopAppShellConfigurator`, `UiServiceApplication` и UI test. Dockerfile использует Maven/JDK 25 и собирает модуль через `-pl ... -am`.
- JKube, Helm chart и Kubernetes manifests отсутствуют. Для K8s docker-compose не переиспользуется как deployment-спецификация: образы собираются Spring Boot, ресурсы приложений — JKube, инфраструктура и umbrella — Helm.

Инварианты README/AGENTS обязательны: inbox handlers остаются без `@Transactional`; событие и бизнес-изменение коммитятся в одной локальной TX; `OutboxPoller` не меняется; события имеют явные `eventType`; Kafka key = `orderId`.

## Goals / Non-Goals

**Goals:**

- Ограничить решение локальными данными трёх существующих сервисов и одним тонким REST/Vaadin UI.
- Сделать порядок обработки событий и конкурентные переходы явными на уровне БД, не полагаясь на глобальный порядок Kafka.
- Сохранить минимальный домен: никаких новых менеджеров саги, generic timeout framework, event sourcing или отдельного scheduler-сервиса.
- Получить один установочный umbrella chart без registry, operators и второго Kubernetes deployment path.

**Non-Goals:**

- Не гарантировать одинаковый порядок наблюдения событий разными сервисами: это невозможно без дополнительной координации. Гарантируются локальная линейризация, терминальность и согласованные компенсации.
- Не добавлять production retention для demo cancellation markers, distributed scheduler, optimistic UI или frontend-инфраструктуру сверх Vaadin Maven plugin.
- Не абстрагировать OrbStack values в универсальную платформу и не добавлять HA/security/operations функции, перечисленные в Out of Scope.

## Decisions

### D1. Deadline — поля заказа, а не отдельная Saga-сущность

В `orders` добавляются nullable `inventory_deadline_at`, `barista_deadline_at` и `cancellation_reason` плюс индексы обоих deadlines. Код причины сохраняется отдельно от человекочитаемого `failure_reason`, чтобы UI после рестарта показывал `TIMEOUT`, `GUEST_REQUEST`, `PREPARATION_FAILED` или `OUT_OF_STOCK` без парсинга текста. Deadlines в REST не expose'атся как техническая диагностика.

Правила установки:

| Событие order-service | inventory deadline | barista deadline |
|---|---|---|
| оформление | `now + inventory-timeout` | `null` |
| первый валидный `inventory.reserved` | `null` | `now + barista-timeout` |
| ранний `barista.drink-started` в `PLACED` | `null` | `now + barista-timeout` |
| повторный `inventory.reserved`/`drink-started` | не менять | не продлевать |
| `inventory.rejected` | `null` | `null` |
| `drink-prepared`, любая отмена | `null` | `null` |

`now` — только часы order-service в момент локальной обработки. Удалённые `reservedAt/startedAt` не используются для продления и разрешения гонок: часы сервисов не синхронизируются. Поздняя доставка может сократить фактическое время ожидания следующей стадии, но не перезапускает его после рестарта/повтора.

Альтернатива — отдельная таблица `saga_timeouts` — отклонена: два срока принадлежат жизненному циклу заказа, а отдельная сущность создала бы вид центрального Saga State без новой возможности.

### D2. Spring Scheduled + короткая транзакция на каждый заказ

Добавляется `OrderTimeoutScheduler` с `@Scheduled(fixedDelayString = "${coffeeshop.saga.timeout-check-interval:1s}")`. Producer core starter уже активирует Spring Scheduling через `@EnableScheduling`; отдельная библиотека и второй scheduler не нужны.

Scheduled-метод только читает небольшой набор ID с просроченными deadlines и вызывает публичный `@Transactional` метод другого бина для каждого ID. Так self-invocation не обходит прокси, а один сбой/lock не удерживает одну длинную TX на всю пачку. Метод `OrderService`:

1. загружает заказ `PESSIMISTIC_WRITE`;
2. повторно проверяет не терминальный статус, наличие и фактическую просроченность конкретного deadline;
3. ничего не делает, если ответ уже выиграл гонку;
4. переводит в `CANCELLED`, сохраняет `TIMEOUT` и stage (`inventory`/`barista`) в details, очищает deadlines;
5. вызывает `OutboxTemplate.publish(order.cancelled)` в той же TX.

Все мутации заказа — guest cancel, confirm/reject, started/prepared/failed и timeout — используют один `findForUpdate`. Поэтому второй обработчик после ожидания lock видит уже новый статус/deadline. Запрос due IDs без lock допускает лишнюю работу при нескольких экземплярах, но не дублирует переход или событие.

Альтернативы in-memory `TaskScheduler`, задержанные сообщения Kafka и `sleep` отклонены: первые два меняют инфраструктуру/гарантии, последний блокирует поток и не переживает рестарт.

### D3. Статусы заказа и событие начала приготовления

Граф становится:

```text
PLACED → CONFIRMED → PREPARING → READY (терминал)
   │          │           │
   │          └─ гостевая/системная отмена → CANCELLED (терминал)
   ├─ гостевая/системная отмена → CANCELLED
   ├─ гостевая/системная отмена из PREPARING → CANCELLED
   └─ REJECTED (терминал)
```

Гостевая отмена допускается в `PLACED/CONFIRMED/PREPARING`, то есть до обработки `barista.drink-prepared`; REST возвращает 409 только для `READY` и уже терминальных заказов. Все активные статусы используют тот же cancellation/outbox/compensation path, независимо от `GUEST_REQUEST`, `PREPARATION_FAILED` или `TIMEOUT`. `COMPLETED`, `Order.complete()` и `OrderEvents.OrderCompleted` удаляются из примера; `READY` включается в terminal set.

Добавляется `BaristaEvents.DrinkStarted(orderId, ticketNo, startedAt)` с `@DomainEvent(eventType = "barista.drink-started")`. Без него order-service не мог бы отличить ожидание в очереди от фактического приготовления и показывал бы клиенту устаревший `CONFIRMED`. Это событие не запрещает гостевую отмену в `PREPARING`. Альтернатива — синхронный вызов order-service из barista — отклонена как нарушение хореографии.

Order-service сворачивает ранние события, а не теряет их:

- `drink-started` в `PLACED`: `confirm().startPreparing()`, запуск barista deadline;
- `drink-prepared` в `PLACED`: `confirm().startPreparing().markReady()`;
- `drink-prepared` в `CONFIRMED`: `startPreparing().markReady()`;
- `drink-failed` в любом активном статусе: одна системная отмена с `PREPARATION_FAILED`;
- события, не соответствующие текущему активному шагу, игнорируются без retry; терминальные статусы никогда не меняются.

Это осознанная семантика «доказательство более поздней стадии подтверждает пропущенные промежуточные». Альтернатива Fatal/retry до прихода reserved отклонена: Kafka не обещает глобальный порядок разных producer'ов, а retry не гарантирует нужную перестановку.

### D4. Ручной тикет и его tombstone реализуются в существующей таблице

`BaristaService.prepare(event)` заменяется на создание только `QUEUED`-тикета без исходящего события. Добавляется статус `CANCELLED`; строки хранятся как varchar, отдельная DB enum-миграция не нужна.

- `start`: lock по `orderId`, только `QUEUED → PREPARING`, затем outbox `drink-started`.
- `prepared`: lock, только `PREPARING → PREPARED`, `preparedAt`, затем outbox `drink-prepared`.
- `fail`: lock, только `PREPARING → FAILED` с обязательной причиной, затем outbox `drink-failed`.
- `cancelTicket`: lock; при отсутствии создаётся `CANCELLED`-тикет-tombstone; `QUEUED/PREPARING → CANCELLED`; `PREPARED/FAILED/CANCELLED` не меняются; событие не публикуется.
- повторный `inventory.reserved`: существующий тикет любого статуса означает no-op. Уникальный `order_id` остаётся второй защитой, но не механизмом восстановления после конфликта.

В поддерживаемой demo-топологии события бариста сериализуются: Kafka ProducerRecord.key = `orderId` для `inventory.reserved` и `order.cancelled`, consumer `concurrency=1` и ровно одна реплика barista. Поэтому обработчики этих событий не выполняют конкурирующие вставки tombstone/ticket; повтор находит существующую строку под lock. `DataIntegrityViolationException` не считается retryable и никакая повторная доставка не предполагается. Увеличение concurrency/replicas без явной обработки конфликта уникальности не поддерживается этим демо.

Отдельная tombstone-таблица бариста не нужна. Автоматический перевод `PREPARED → FAILED/CANCELLED` удаляется, поскольку он переписывал бы терминальное состояние.

### D5. Склад хранит терминальные решения и выполняет consumption listener

Новая локальная таблица `inventory_order_decisions(order_id PK, decision, decided_at)` хранит `REJECTED` и `CANCELLED`. Перед любыми проверками резерва `reserve()` читает решение: наличие любого из них делает поздний/повторный `order.placed` no-op без изменений stock и без нового `inventory.reserved`/`inventory.rejected`.

- При первой нехватке `reserve()` записывает `REJECTED` и публикует `inventory.rejected` в той же TX. Отдельный inbox handler не создаёт второй источник решения: запись и outbox остаются в исходном reserve-потоке, поэтому первичная публикация сохраняется. Повтор после replenish видит `REJECTED` и не резервирует заново.
- При `order.cancelled` записывается `CANCELLED` в той же TX, что release; это закрывает cancel-before-placed и повтор placed после компенсации.
- Успешный reserve по-прежнему защищён существующими reservation rows; отдельное `RESERVED`-решение не требуется.

Таблица не является центральным состоянием саги: она принадлежит только складским inbox decisions. Штатный retry после отката TX повторно выполняет первичную запись/публикацию; после committed решения доставка с новым messageId становится бизнес-no-op.

Добавляется `InventoryBaristaListener` для `barista.drink-prepared` без `@Transactional` на handler. `consume(orderId)`:

1. блокирует все reservations заказа;
2. если все уже `CONSUMED` — no-op; если они `RELEASED`/отсутствуют — поздний prepared no-op;
3. для набора `RESERVED` блокирует stock rows в алфавитном порядке и применяет существующий `StockLevel.consume()` ко всем ингредиентам;
4. переводит весь набор в `CONSUMED` одной TX, без нового доменного события.

`release()` также блокирует reservations заказа, записывает `CANCELLED`, обрабатывает только `RESERVED`, блокирует stock в том же алфавитном порядке и публикует `inventory.released` лишь если хотя бы один резерв фактически освобождён. `CONSUMED/RELEASED` не изменяются. Общий порядок locks (reservations заказа → stock по коду) исключает deadlock между consume/release; атомарность не даёт частичного набора.

Если prepared и cancelled приходят из разных producer'ов, порядок их обработки складом определяет исход: prepared первым → `CONSUMED`, cancelled первым → `RELEASED`. После обоих не остаётся `RESERVED`, двойного изменения stock нет. Это локально детерминированный компромисс вместо невозможного глобального порядка.

### D6. REST — минимальный адаптер для UI, не второй путь саги

Новые/изменённые контракты:

- order: `GET /api/menu`; существующие `GET/POST /api/orders`, `GET /{id}`, `POST /{id}/cancel`; `OrderResponse` дополняется строками заказа и `cancellationReason`.
- barista: существующий `GET /api/barista/tickets`; `POST /api/barista/tickets/{orderId}/start`, `.../prepared`, `.../failed` с `{reason}`. Response содержит все время/причину, нужные UI.
- inventory: существующий `GET /api/inventory/stock`; `GET /api/inventory/reservations`; `POST /api/inventory/stock/{code}/replenish` с положительным `amount`; `PUT /api/inventory/stock/{code}` с абсолютным `onHand`.

Коррекция создаёт `StockLevel(code, unit, newOnHand, reserved)`, поэтому существующий constructor validation отклоняет negative и `onHand < reserved`; новый domain method не нужен. Replenish использует существующий `StockLevel.replenish()`. Оба REST-метода сначала загружают изменяемую строку через существующий `StockLevelRepository.findForUpdate(code)` и соблюдают общий алфавитный порядок stock locks. Так коррекция сериализуется с reserve/release/consume и не перезаписывает их параллельные изменения или расходится с reservations. Методы изменяют только stock и ничего не публикуют. Ручных reserve/release/consume нет.

Нарушения входа → 400, отсутствие сущности → 404, недопустимый переход → 409, в едином для текущих controllers формате `ProblemDetail`. Для barista/inventory добавляются локальные advice без нового общего web-framework. UI показывает `detail`, не сырой JSON.

### D7. Отдельный тонкий UI-модуль и Vaadin 25.3.7

Уже существует aggregator `txbox-coffeeshop-ui` (`packaging=pom`) с runnable `txbox-coffeeshop-admin-ui-service`; он переиспользуется, а не создаётся заново. `MainLayout`, `RootView` с `@Route("/")`, `TxboxCoffeeshopAppShellConfigurator`, `UiServiceApplication` и существующий UI test сохраняются и развиваются. Сам configurator и его `@StyleSheet(Aura.STYLESHEET)` сохраняются, но существующие `@Push` и `com.vaadin.flow.component.page.Push` import удаляются. Бариста и склад добавляются как `@Route("barista")` и `@Route("inventory")`. Локальные DTO повторяют только REST-поля; зависимостей на domain, TxBox, Kafka, JPA или PostgreSQL нет. `vaadin-dev` удаляется из runnable POM, а не из чужих modules.

Канонический reactor: `txbox-coffeeshop-ui` добавляется в `<modules>` example parent, а его прямая запись из root `<modules>` удаляется. Root получает UI через `txbox-examples → txbox-coffeeshop-example → txbox-coffeeshop-ui → txbox-coffeeshop-admin-ui-service`; одновременного direct+nested включения нет. Изменения root/example POM выполняются хирургически поверх текущих dirty edits. Aggregator не считается jar-app: OCI image, Dockerfile `MODULE_PATH` и JKube chart создаются только во вложенном admin module.

REST-доступ использует **Spring Boot 4 HTTP Service Clients**, а не прямой `RestClient`. Создаются три declarative `@HttpExchange`-интерфейса: `OrderHttpService`, `InventoryHttpService`, `BaristaHttpService`. Их `@GetExchange`/`@PostExchange`/`@PutExchange`-методы покрывают ровно endpoints D6, включая menu/orders/cancel, stock/reservations/replenish/correction и tickets/start/prepared/failed. Относительные paths задаются в Exchange-annotations, absolute hosts в annotations не hard-code'ятся.

`@ImportHttpServices` регистрирует интерфейсы в named groups `order`, `inventory`, `barista`; Boot 4 создаёт singleton generated proxy beans без ручных `HttpServiceProxyFactory`. Group properties задают общие base URLs и необходимые connection/read timeouts через существующие `ORDER_SERVICE_URL`, `INVENTORY_SERVICE_URL`, `BARISTA_SERVICE_URL` и env-backed configuration. Тонкий client adapter на границе UI превращает ProblemDetail и transport/timeout errors в понятные сообщения; retry-политика и Resilience4j не добавляются.

Каждая view загружает данные при входе и из refresh button через эти proxies. Действия выполняются обычными кнопками/dialogs; после ответа список перечитывается. После реализации в UI отсутствуют как аннотация `@Push`, так и её import: статическая проверка подтверждает фактическое удаление, а не только отсутствие новых additions. `UI.poll`, timers, WebSocket/reactive clients и browser tests не добавляются. Авторизации, custom theme, Feign и общий client framework нет.

**Выбор версии и источник:**

- Context7 `/vaadin/docs`, `articles/upgrading/index.adoc` и `upgrading/25-2-to-25-3.adoc` (docs 25.3.x): Vaadin 25 требует Java 21+, Spring Boot 4.1+ и Node 24; это совместимо с Java 25/Boot 4.1.2.
- Официальный Maven Central metadata `com.vaadin:vaadin-bom` (`lastUpdated=20261202140248`) содержит стабильную `25.3.7`; более новая `25.4.0-rc1` — release candidate. Поэтому фиксируется `vaadin.version=25.3.7`, не `latest` и не RC.

Существующий UI aggregator сохраняет `vaadin.version=25.3.7`, импорт `vaadin-bom` и `vaadin-maven-plugin`; runnable сохраняет `vaadin-spring-boot-starter`. Текущая `vaadin-dev` dependency удаляется: production bundle достаточно для демо, live reload не требуется. Frontend goals и существующие plugin/layout не пересоздаются без необходимости.

Context7 `flow/configuration/development-mode/node-js.adoc` и `production-build.adoc` подтверждают, что `prepare-frontend` проверяет Node 24/npm 11+ и автоматически устанавливает подходящий Node в `~/.vaadin`, если глобального нет. Поэтому отдельный Node base image или frontend-maven-plugin не добавляется; Docker кэширует `/root/.vaadin` аналогично `/root/.m2`.

Альтернатива Vaadin внутри order-service отклонена: она смешала бы бизнес-сервис с тремя ролями и потянула бы frontend в его runtime. Три UI тоже отклонены прямым требованием.

### D8. Docker и конфигурация остаются едиными для демо

В reactor/Dockerfile добавляются POM/src существующих UI modules; deployable `MODULE_PATH=txbox-examples/txbox-coffeeshop-example/txbox-coffeeshop-ui/txbox-coffeeshop-admin-ui-service`, а aggregator используется только для reactor inheritance. Compose запускает `coffeeshop-ui` на `8083:8080`, передаёт внутренние URL `http://order-service:8080`, `http://inventory-service:8080`, `http://barista-service:8080` и зависит от трёх сервисов. UI не зависит от Kafka/БД.

В `order-service.environment` docker-compose явно пробрасывает все три настройки с Compose defaults, поэтому shell env реально попадают в контейнер:

```yaml
COFFEESHOP_INVENTORY_TIMEOUT: ${COFFEESHOP_INVENTORY_TIMEOUT:-2m}
COFFEESHOP_BARISTA_TIMEOUT: ${COFFEESHOP_BARISTA_TIMEOUT:-5m}
COFFEESHOP_TIMEOUT_CHECK_INTERVAL: ${COFFEESHOP_TIMEOUT_CHECK_INTERVAL:-1s}
```

Order configuration получает:

```yaml
coffeeshop:
  saga:
    inventory-timeout: ${COFFEESHOP_INVENTORY_TIMEOUT:2m}
    barista-timeout: ${COFFEESHOP_BARISTA_TIMEOUT:5m}
    timeout-check-interval: ${COFFEESHOP_TIMEOUT_CHECK_INTERVAL:1s}
```

README использует длительные defaults для обычного happy path и короткие env override для timeout-приёмки. Полный reset — `docker compose down -v` перед чистым прогоном; старые события/заказы не являются production migration contract.

### D9. Проверки ограничены существующими контрактными тестами и ручной приёмкой

Новые тесты не создаются. Минимально обновляются только существующие:

- `OrderTest`: happy path заканчивается `READY`, assertions `complete()/COMPLETED` заменяются новым терминальным контрактом;
- `EventContractTest`: `order.completed` заменяется на `barista.drink-started` в ожидаемом registry и round-trip существующего barista events теста; общий размер registry остаётся 8.

Остальные тесты не расширяются. Реализационная проверка может собрать затронутый reactor с `-DskipTests`, но это не объявляется PASS функциональных сценариев или предыдущего change. Чек-лист ниже переносится в README; фактическое выполнение — отдельная ручная работа пользователя.

### D10. Четыре локальных Buildpacks image с проверенным Java 25 stack

Каждый deployable Java module настраивает существующий `spring-boot-maven-plugin` на собственный image:

- `coffeeshop/order-service:0.0.1-SNAPSHOT`
- `coffeeshop/inventory-service:0.0.1-SNAPSHOT`
- `coffeeshop/barista-service:0.0.1-SNAPSHOT`
- `coffeeshop/coffeeshop-ui:0.0.1-SNAPSHOT`

В конфигурации image фиксируются `builder=paketobuildpacks/builder-noble-java-tiny:0.0.227`, `runImage=paketobuildpacks/ubuntu-noble-run-tiny:0.0.167`, `BP_JVM_VERSION=25`. Версии не выдуманы:

- Context7 Spring Boot 4.1 `maven-plugin/build-image`: `build-image` использует Docker daemon текущего Docker CLI context; `imageName`, `builder`, `runImage` настраиваются в plugin; default builder — Noble Java Tiny.
- Официальный GitHub release `builder-noble-java-tiny` `v0.0.227` от 2026-11-28 содержит `ubuntu-noble-run-tiny:0.0.167` и `bellsoft-liberica:11.10.6`.
- Официальный release `bellsoft-liberica:11.10.6` содержит JDK/JRE `25.0.5`; README подтверждает `BP_JVM_VERSION=25`.

Pinned versions выбраны вместо подвижного `latest`, чтобы pipeline был воспроизводимым. Альтернативы JIB и `k8s:build` отклонены прямым требованием.

Официальная OrbStack Kubernetes documentation подтверждает общий container engine: локально построенные images сразу доступны Pods, registry не нужен; для не-`:latest` используется `imagePullPolicy: IfNotPresent`. Поэтому все chart defaults содержат именно эти четыре локальных tag и policy. Helm values позволяют заменить полные image names/tags, но registry profiles не создаются.

### D11. JKube отвечает только за descriptors и application charts

В example parent фиксируется `org.eclipse.jkube:kubernetes-maven-plugin:1.20.0` — текущий release по официальному Maven Central metadata (`lastUpdated=20260721144958`). Документация JKube 1.20.0 подтверждает `src/main/jkube`, `Chart.helm.yaml`, `values.helm.yaml`, `k8s:resource`, `k8s:helm`, `k8s:helm-lint` и путь generated chart `target/jkube/helm/<chart>/kubernetes`.

Каждый из четырёх app modules получает минимальные fragments для точных env, image/pullPolicy, probes, resources и Service; chart names — `order-service`, `inventory-service`, `barista-service`, `coffeeshop-ui`. Точные timeouts и service URLs параметризуются через `values.helm.yaml`/Helm parameters, а не редактируются в generated YAML.

Pipeline из README выполняется от корня репозитория:

```bash
EXAMPLE=txbox-examples/txbox-coffeeshop-example
ROOT_APPS=txbox-examples/txbox-coffeeshop-example/txbox-coffeeshop-services/txbox-coffeeshop-order-service,txbox-examples/txbox-coffeeshop-example/txbox-coffeeshop-services/txbox-coffeeshop-inventory-service,txbox-examples/txbox-coffeeshop-example/txbox-coffeeshop-services/txbox-coffeeshop-barista-service,txbox-examples/txbox-coffeeshop-example/txbox-coffeeshop-ui/txbox-coffeeshop-admin-ui-service
APPS=txbox-coffeeshop-services/txbox-coffeeshop-order-service,txbox-coffeeshop-services/txbox-coffeeshop-inventory-service,txbox-coffeeshop-services/txbox-coffeeshop-barista-service,txbox-coffeeshop-ui/txbox-coffeeshop-admin-ui-service

mvn -pl "${ROOT_APPS}" -am -DskipTests install
mvn -f "${EXAMPLE}/pom.xml" -pl "${APPS}" clean k8s:resource
mvn -f "${EXAMPLE}/pom.xml" -pl "${APPS}" spring-boot:build-image -DskipTests
mvn -f "${EXAMPLE}/pom.xml" -pl "${APPS}" k8s:helm
mvn -f "${EXAMPLE}/pom.xml" -pl "${APPS}" k8s:helm-lint
```

Полный `ROOT_APPS` install готовит dependencies и все четыре runnable artifacts; прежний aggregator-only install неполон. Maven `clean` перед каждым `k8s:resource` обязателен: JKube 1.20.0 не удаляет stale per-resource YAML из `target`, поэтому без чистой регенерации возможны duplicate Services. Дополнительный cleanup script/post-processing не создаётся. Auto `jkube-service` исключён в example POM, потому что Services задаются explicit fragments; это устраняет второй источник Service descriptors.

`build-image -DskipTests` используется для всех четырёх modules: UI иначе сталкивается с pre-existing `TestContainersConfiguration` discovery. Обязательный deployment-порядок остаётся clean resource → build-image → helm; `k8s:build`, `k8s:push`, `k8s:apply` и `k8s:helm-install` не используются. Helm install выполняется отдельной ручной командой над packaged umbrella и не входит в автоматический PASS.

### D12. Source umbrella собирает generated app charts и инфраструктуру

Source layout:

```text
txbox-coffeeshop-example/
├── txbox-coffeeshop-ui/                         # существующий aggregator, не jar-app
│   └── txbox-coffeeshop-admin-ui-service/       # runnable app + src/main/jkube
├── txbox-coffeeshop-services/*/
│   └── src/main/jkube/                         # app resource/Helm fragments
└── deployment/helm/coffeeshop/
    ├── Chart.yaml                              # четыре локальные file:// dependencies
    ├── values.yaml                             # images, resources, timeouts, credentials, storage
    ├── .gitignore                              # /charts/, /Chart.lock
    └── templates/
        ├── postgresql-secret.yaml
        ├── postgresql-init-configmap.yaml
        ├── postgresql-statefulset.yaml
        ├── postgresql-service.yaml
        ├── kafka-deployment.yaml
        ├── kafka-service.yaml
        └── kafka-topic-job.yaml
```

`Chart.yaml` версии `0.0.1-SNAPSHOT` ссылается на четыре generated directories `file://../../../<module>/target/jkube/helm/<chart>/kubernetes`; для UI это `file://../../../txbox-coffeeshop-ui/txbox-coffeeshop-admin-ui-service/target/jkube/helm/coffeeshop-ui/kubernetes`, а не aggregator path. `helm dependency build deployment/helm/coffeeshop` упаковывает charts runnable modules в source umbrella `charts/`; этот generated каталог и `Chart.lock` игнорируются. Remote chart repositories нет.

Из `EXAMPLE` выполняются:

```bash
helm dependency build deployment/helm/coffeeshop
helm lint deployment/helm/coffeeshop
helm package deployment/helm/coffeeshop --destination target/helm
helm template coffeeshop target/helm/coffeeshop-0.0.1-SNAPSHOT.tgz --namespace coffeeshop-demo
```

Итог `target/helm/coffeeshop-0.0.1-SNAPSHOT.tgz` self-contained: установка не читает исходные application chart directories. `target/` и generated dependencies не коммитятся. Альтернатива собственный Maven assembly/скрипт отклонена: штатный Helm dependency/package уже выполняет необходимую работу.

Проверенный после чистой регенерации rendered inventory: **15 resources и ровно 6 Services** — `order-service`, `inventory-service`, `barista-service`, `coffeeshop-ui`, `kafka`, `postgresql`; остальные resources — четыре app + Kafka Deployments, PostgreSQL StatefulSet/PVC, init ConfigMap/Secret и topic Job. Прежний ориентир 19 resources не используется.

### D13. Один PostgreSQL с init трёх БД и один Kafka KRaft

PostgreSQL — один StatefulSet `postgresql`, одна реплика, Service `postgresql:5432`, один `volumeClaimTemplate`, смонтированный в `/var/lib/postgresql/data`; `PGDATA=/var/lib/postgresql/data/pgdata`. ConfigMap содержит один `docker-entrypoint-initdb.d` script, который на пустом data directory через `psql` создаёт три базы: `coffeeshop_order`, `coffeeshop_inventory`, `coffeeshop_barista`. Demo username/password и размер PVC находятся в values, Secret — обычный demo Secret без external secrets.

Каждый бизнес-service получает собственный `SPRING_DATASOURCE_URL=jdbc:postgresql://postgresql:5432/<database>` и те же demo credentials. Liquibase запускается в каждом приложении независимо; schemas/tables не разделяются. Удаление pod не удаляет PVC, поэтому данные сохраняются. `helm uninstall` сам по себе не считается удалением данных: полный demo uninstall завершается удалением namespace и его PVC.

Kafka — один Deployment `kafka` с `apache/kafka:4.2.2`, KRaft без ZooKeeper, Service `kafka:9092`, одна реплика и `emptyDir` для broker data. Job `kafka-topic-init` с тем же image проверяет broker и идемпотентно создаёт `coffee.events` с тремя partitions и RF=1. Job backoff используется вместо предположения о порядке Helm.

У order/inventory/barista есть initContainers:

1. `postgresql:17-alpine` выполняет один `pg_isready` для нужной базы;
2. `apache/kafka:4.2.2` выполняет один `kafka-topics.sh --describe` для `coffee.events`.

Нет shell wait-loops и `sleep`: неуспешный initContainer перезапускается Kubernetes с backoff. Так произвольный порядок создания resources не требует ручного reinstall. Vaadin не блокируется на бизнес-services: до их готовности UI показывает обычную REST-ошибку и позволяет refresh. Альтернативы operator и три StatefulSet PostgreSQL отклонены.

### D14. Минимальные workloads, probes, resources и Services

Все приложения и Kafka — Deployments с `replicas:1`; PostgreSQL — StatefulSet с `replicas:1`. Для трёх бизнес-services startup/readiness/liveness используют соответственно Actuator health endpoints; UI использует HTTP `/` для всех трёх probes, и этот маршрут гарантированно обслуживает существующая `RootView` с `@Route("/")`, поэтому Actuator в UI не добавляется. PostgreSQL probes выполняют `pg_isready`, Kafka probes — `kafka-broker-api-versions.sh`.

Requests/limits каждого приложения, Kafka и PostgreSQL задаются через values с небольшими demo defaults. Нет HPA/PDB/HA. `order-service`, `inventory-service`, `barista-service`, `kafka`, `postgresql` — ClusterIP; `coffeeshop-ui` — NodePort `30083`. UI env: `http://order-service:8080`, `http://inventory-service:8080`, `http://barista-service:8080`; saga timeouts передаются order-service через уже введённые env.

README install/acceptance:

```bash
docker context use orbstack
orb start k8s
helm install coffeeshop target/helm/coffeeshop-0.0.1-SNAPSHOT.tgz \
  --namespace coffeeshop-demo --create-namespace
kubectl -n coffeeshop-demo wait --for=condition=complete job/kafka-topic-init --timeout=10m
kubectl -n coffeeshop-demo wait --for=jsonpath='{.status.readyReplicas}'=1 statefulset/postgresql --timeout=10m
kubectl -n coffeeshop-demo wait --for=condition=Available \
  deployment/order-service deployment/inventory-service deployment/barista-service \
  deployment/coffeeshop-ui deployment/kafka --timeout=10m
kubectl -n coffeeshop-demo get pods,services,pvc
```

Ожидаются четыре application pods, `kafka`, `postgresql-0`, завершённый topic Job, шесть Services и один PostgreSQL PVC. UI: `http://localhost:30083`. Uninstall: `helm uninstall coffeeshop -n coffeeshop-demo`, затем `kubectl delete namespace coffeeshop-demo`.

## Implementation Waves and Ownership

Реализация идёт в текущем dirty worktree: UI skeleton и другие staged/uncommitted изменения должны сохраниться. Ни один coder не выполняет reset/clean/unstage, не удаляет существующие tests/skeleton, не запускает Maven/Helm/linters и не коммитит чужие/generated changes. Clean HEAD worktree не используется, поскольку текущий UI skeleton незакоммичен. Planner не читал staged diff и не делает предположений о его hunks; смешанные owned файлы остаются пользователю по протоколу ниже. Skills являются рекомендациями; AGENTS, TxBox invariants и явные ограничения change выше их Boot 3 examples и production-советов.

| Wave | Владелец и prerequisites | Скоуп и обязательные skills |
|---|---|---|
| 1 | **Coder A**, после утверждения этого плана | Только `txbox-coffeeshop-domain/**`: events/statuses и два существующих contract tests. Skills: `java-25-guideline-thelameres`, `event-driven-messaging`, `multi-module-maven`, `codefmt`. |
| 2 | **Coder B**, после A | Только `txbox-coffeeshop-order-service/**`: deadlines, JPA/config/REST. Skills: Java 25, `spring-data-jpa`, `transactional-patterns`, `scheduled-tasks`, `configuration-properties`, `data-access-and-migrations`, `rest-api-conventions`, `problem-details-rfc9457`, `event-driven-messaging`, `codefmt`. |
| 2 | **Coder C**, после A | Только `txbox-coffeeshop-barista-service/**`: ручные тикеты и компенсация. Skills: Java 25, `spring-data-jpa`, `transactional-patterns`, `event-driven-messaging`, `rest-api-conventions`, `problem-details-rfc9457`, `codefmt`. |
| 2 | **Coder D**, после A | Только `txbox-coffeeshop-inventory-service/**`: decisions, stock locks, REST. Skills: Java 25, `spring-data-jpa`, `transactional-patterns`, `event-driven-messaging`, `idempotency-patterns`, `data-access-and-migrations`, `rest-api-conventions`, `problem-details-rfc9457`, `codefmt`. |
| 2 | **Coder E**, после A; общего README нет | `txbox-coffeeshop-ui/**`, плюс только module registration в root/example POM. Сохраняет skeleton/test, удаляет `vaadin-dev`, реализует HTTP Service Clients по D6 без domain dependency. Skills: Java 25, `http-interface-clients`, `vaadin-form-layout`, `vaadin-frontend-design`, `multi-module-maven`, `spring-boot-skill`, `codefmt`. Boot 4 `@ImportHttpServices` обязателен, Boot 3 registration не копируется. |
| 3 | **Coder F**, после B–E | Один владеет `docker/**`, `docker-compose.yml`, `deployment/**`, общим README и поздними JKube/build-image plugin edits в example/app POM. Переносит README facts B–E и выравнивает reactor. Skills: `multi-module-maven`, `container-native-deployment`, `deployment-and-delivery`, `configuration-properties`, Java 25/`codefmt` для Java-конфигов. Не запускает Maven/Helm/OrbStack. |

Правила непересекающихся ownership-зон:

- B–E не редактируют общий README/deployment и сообщают F факты для документации списком owned files и поведения. F не меняет их Java production files.
- E одновременно владеет всеми UI POM/src и записями root/example module registration. F вносит поздние JKube/build-image edits в те же POM только после завершения E; никакой параллельной работы над POM нет.
- F владеет общими Docker/Compose/Helm/README файлами единолично. Коммиты от coders не требуются. Отдельный commiter сначала проверяет `git diff --cached` и hunk-level ownership каждого кандидата. Если owned файл содержит pre-existing staged hunks, его commit запрещён: index не меняется, файл передаётся пользователю. Path-only `git add <owned paths>` и commit by path не используются как доказательство ownership; reset/clean/unstage и сложный hunk-staging tooling запрещены, смешанный файл безопаснее оставить пользователю.
- `codefmt` применяется только к owned files; objective Maven/test/linter/Helm execution этим не подменяется.

После соответствующих волн **tester** с `spring-boot-verification` выполняет все Maven/static Helm gates из tasks §8. Его Boot 3 baseline/examples не переносятся механически на Boot 4.1.2. После реализации **validator** применяет `java-code-review`, `vaadin-usage-review` и `ponytail-review`; это не coders и не новые test suites. Пользователь отдельно выполняет ручную Saga/Kubernetes приёмку. Новые автотесты, production-hardening, security/SBOM work, retry framework, MapStruct и новые response envelopes не добавляются даже при рекомендациях общих skills.

## Risks / Trade-offs

- [Разные сервисы видят prepared/cancelled в разном порядке] → В order победитель фиксируется под row lock; в inventory один lock-набор даёт ровно один `CONSUMED` или `RELEASED`. Не заявляется глобально одинаковый промежуточный/физический исход.
- [Ранний prepared сворачивает промежуточные статусы] → Это предотвращает потерю терминального ответа; UI может не показать `CONFIRMED/PREPARING`, что является допустимым следствием доставки без глобального порядка.
- [Гостевая отмена гонится с реальным началом у бариста] → Право отмены определяется статусом, уже зафиксированным order-service под lock; если cancel зафиксирован первым, поздние started/prepared игнорируются и запускается компенсация.
- [Pessimistic locks увеличивают ожидание] → Каждая TX короткая, порядок stock locks алфавитный; scheduler не держит пакетную TX и не вызывает broker внутри неё.
- [Автоустановка Node требует сети при первой frontend-сборке] → Официальный Vaadin mechanism и Docker cache `/root/.vaadin`; README фиксирует это вместо скрытого системного требования.
- [Старые volumes могут содержать `COMPLETED` или старые события] → Перед обновлённым демо выполняется `down -v`; compatibility schema/event migration не создаётся для исследовательского примера.
- [Pinned Buildpacks images устаревают и требуют обновления] → Версии и официальные release-источники собраны в D10; обновление выполняется осознанной правкой values/plugin config, не подвижным `latest`.
- [Init containers могут ожидать failed Kafka/PostgreSQL бесконечно] → Startup probes и `kubectl get pods` показывают причину; после восстановления инфраструктуры backoff продолжает запуск без reinstall.
- [Удаление namespace уничтожает PVC] → README отдельно предупреждает, что полный uninstall стирает demo-данные; persistence проверяется удалением pod, а не namespace.
- `shortcut: barista поддерживает только concurrency=1 и одну реплику; перед масштабированием добавить обработку конкурентного создания/cancel тикета без расчёта на retry unique violation.`
- `shortcut: решения REJECTED/CANCELLED и история резервов/тикетов не очищаются по retention, добавить очистку только при выходе за пределы короткого демо.`
- `shortcut: UI без авторизации и demo credentials в values доступны всем в локальной демо-сети, добавить security/external secrets перед публичным развёртыванием.`
- `shortcut: Kafka emptyDir при пересоздании брокера теряет топик, records и offsets; в этом случае выполнить полный clean reset namespace с новым topic Job, добавить persistent storage только при необходимости переживать брокер-restart.`
- `shortcut: chart рассчитан только на OrbStack, добавлять cluster-specific values/profiles только при появлении второй целевой среды.`
- `shortcut: функциональные и Kubernetes сценарии проверяются вручную, добавить автоматические тесты отдельной последующей работой перед использованием как регрессионного примера.`

## Migration Plan

1. Остановить демо и очистить старые данные: `docker compose down -v`. Это также исключает чтение удалённого `COMPLETED` из старой БД и старых `order.completed` из перезапущенного Kafka.
2. Применить новые append-only Liquibase changesets: три колонки и два deadline-индекса в order, `inventory_order_decisions` в inventory. Существующие changesets не переписываются; barista schema не меняется.
3. Обновить domain/services и UI одной реализационной серией, затем собрать нужные modules с `-am -DskipTests package`. Новые события разворачиваются одновременно на всех трёх сервисах, чтобы scanner знал `barista.drink-started`.
4. Запустить обновлённый compose, проверить Liquibase validate/JPA startup и продолжить только ручную приёмку по README. Отсутствие автоматического функционального PASS явно сохраняется в документации.
5. Для OrbStack сначала выполнить resource → build-image → helm и статические chart checks, затем install packaged `.tgz` в отдельный namespace. Не смешивать данные docker-compose и Kubernetes: у K8s собственный PostgreSQL/PVC.
6. Откат выполняется возвратом кода и повторным `down -v` для compose либо `helm uninstall` + удалением demo namespace для Kubernetes. Обратная DB-миграция и compatibility listeners для новых событий не создаются: сохранение demo-данных между версиями не входит в скоуп.

## Чек-лист ручной приёмки для README

### Общая подготовка

- [ ] Выполнить `docker compose down -v`, задать для обычных сценариев `COFFEESHOP_INVENTORY_TIMEOUT=2m`, `COFFEESHOP_BARISTA_TIMEOUT=5m`, затем `docker compose up -d --build`.
- [ ] Открыть `http://localhost:8083`; убедиться, что «Клиент», «Бариста», «Склад» доступны без login, нет технических разделов и кнопок reserve/release/consume.
- [ ] Для timeout-сценариев перезапустить order-service с `COFFEESHOP_INVENTORY_TIMEOUT=15s`, `COFFEESHOP_BARISTA_TIMEOUT=20s`, `COFFEESHOP_TIMEOUT_CHECK_INTERVAL=500ms`; для рестарта записывать время оформления/подтверждения.
- [ ] Перед каждым сценарием записать `onHand/reserved/available` нужных ингредиентов. Все ожидания выполняются реальным действием человека/scheduler; искусственные `sleep` в коде не используются.

### 1. Happy path до READY

- [ ] В «Клиент» оформить заказ минимум с одной позицией; после refresh видны ID, состав и `PLACED`, затем `CONFIRMED`.
- [ ] В «Склад» проверить новый `RESERVED`: `reserved` вырос, `onHand` не изменился.
- [ ] В «Бариста» убедиться, что тикет остаётся `QUEUED` и заказ не становится `READY` без человека.
- [ ] Нажать «Начать»: тикет `PREPARING`, заказ после refresh `PREPARING`, гостевая отмена остаётся доступна до prepared.
- [ ] Нажать «Готово»: тикет `PREPARED`, заказ `READY`; действия отмены/выдачи/completed отсутствуют.
- [ ] В «Склад» проверить `CONSUMED`: и `onHand`, и `reserved` уменьшились ровно на зарезервированные количества; повторный refresh ничего не меняет.

### 2. Out-of-stock

- [ ] Для ингредиента без активных резервов установить `onHand=0` коррекцией; попытка negative или `onHand < reserved` должна дать понятную 400-ошибку без изменений.
- [ ] Оформить заказ с этим ингредиентом; клиент видит `REJECTED` и детали нехватки.
- [ ] Проверить отсутствие нового частичного резерва и нового активного тикета; остальные ингредиенты не изменились.
- [ ] Пополнить ингредиент положительным amount и убедиться, что доступный остаток восстановлен без доменного события/ручного reserve.
- [ ] После replenish повторно ввести исходный `order.placed` с новым messageId: сохранённое решение `REJECTED` блокирует новый резерв и тикет, stock не меняется, новый `inventory.rejected`/`reserved` не публикуется; первичный rejection ранее был записан и опубликован одной TX.

### 3. Barista failure

- [ ] Оформить заказ, дождаться `QUEUED`, нажать «Начать», затем «Ошибка» с уникальной причиной.
- [ ] Проверить `FAILED` и причину у тикета, `CANCELLED` + `PREPARATION_FAILED` у заказа.
- [ ] Проверить `RELEASED` и возврат `reserved` к исходному значению без увеличения `onHand` сверх исходного.
- [ ] Обновить разделы повторно: терминальные статусы и остатки не меняются, ручные кнопки недоступны.

### 4. Client cancellation

- [ ] Оформить и дождаться `CONFIRMED`, но не начинать тикет; отменить с причиной гостя.
- [ ] Проверить `CANCELLED` + `GUEST_REQUEST`, тикет `CANCELLED`, все резервы `RELEASED`, исходные stock values.
- [ ] Повторная гостевая отмена отклоняется без нового события/изменений.
- [ ] Отдельным заказом начать приготовление и отменить в `PREPARING` до prepared: UI/REST принимают отмену, заказ `CANCELLED`/`GUEST_REQUEST`, активный тикет закрывается и резерв освобождается тем же compensation path, что при timeout/failure.
- [ ] После обработки prepared заказ `READY`: UI скрывает отмену, REST возвращает 409, поздняя попытка не создаёт `order.cancelled` и не изменяет `CONSUMED`.

### 5. Inventory timeout

- [ ] Остановить `inventory-service` и `barista-service`, оформить заказ и не давать ответа склада до истечения inventory timeout.
- [ ] Проверить `CANCELLED` + `TIMEOUT`, details стадии inventory; barista deadline не создаётся повторно.
- [ ] Запустить сервисы и дождаться обработки накопленных событий: ни один резерв не остаётся `RESERVED`, тикет не остаётся активным, заказ не воскрешается.
- [ ] Повторно обновить stock: компенсация не увеличивает доступный остаток дважды.

### 6. Barista timeout, включая PREPARING

- [ ] Оставить тикет `QUEUED` после `CONFIRMED` до истечения barista timeout: заказ `CANCELLED` + `TIMEOUT`/barista, тикет `CANCELLED`, резерв `RELEASED`.
- [ ] Повторить сценарий, но нажать «Начать» и не завершать: старт не продлевает deadline; отмена происходит по исходному сроку, `PREPARING`-тикет закрывается.
- [ ] Поздние ручные действия по cancelled-тикету отклоняются; заказ остаётся `CANCELLED`.

### 7. Restart с активными deadlines

- [ ] Inventory: остановить inventory, оформить заказ при timeout 60s, примерно через половину срока перезапустить только order-service. Отмена должна наступить около исходного deadline, а не через полные 60s после рестарта.
- [ ] Barista: получить `CONFIRMED` при timeout 60s, не завершать тикет, примерно через половину срока перезапустить order-service. Ожидается timeout по исходному сроку и одна компенсация.
- [ ] До и после рестарта причина и статус доступны через обычный клиентский UI; in-memory scheduler state не требуется.

### 8. Late events и обратный порядок

Для детерминированной вставки README должен дать шаблон `kafka-console-producer` с обязательными headers `txbox-message-id` (новый UUID для бизнес-повтора), `txbox-event-type`, `txbox-aggregate-type`, `txbox-aggregate-id`, JSON payload и **ProducerRecord.key = orderId**. Только headers недостаточны: без key нарушаются partitioning и последовательная обработка. Формат проверен по Kafka 4.2.2 `ConsoleProducer`/`LineMessageReader`: headers, key и value разделяются выбранными delimiter.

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

Каждая stdin-строка имеет вид:

```text
txbox-message-id:<NEW_UUID>,txbox-event-type:<EVENT_TYPE>,txbox-aggregate-type:<AGGREGATE>,txbox-aggregate-id:<ORDER_ID>|<ORDER_ID>|<EVENT_JSON>
```

`ORDER_ID` в `txbox-aggregate-id`, key и `orderId` JSON обязан совпадать. Для повтора бизнес-события `NEW_UUID` отличается, а key/payload orderId сохраняются. Это fault injection через CLI, а не функция/диагностика UI.

- [ ] **Cancelled до позднего placed:** для нового UUID опубликовать `order.cancelled`, затем валидный `order.placed`. На складе marker блокирует резерв и оба ответа inventory; у бариста остаётся только `CANCELLED`-tombstone; stock не меняется.
- [ ] **Cancelled до позднего reserved:** для реального уже отменённого заказа повторно опубликовать `order.cancelled`, затем `inventory.reserved`. Бариста не активирует tombstone и не публикует started/prepared/failed, а order-service игнорирует поздний ответ без NotFound/retry.
- [ ] **Поздний placed после реальной компенсации:** повторить payload ранее отменённого заказа с новым messageId. Новый резерв не создаётся, stock не меняется.
- [ ] **Поздний reserved после timeout:** ввести `inventory.reserved` для реального timeout-cancelled заказа. Order остаётся `CANCELLED`, barista deadline не появляется, новый тикет не активируется.
- [ ] **Поздний prepared после отмены:** ввести `barista.drink-prepared` для отменённого заказа с `RELEASED`-резервами. Order не становится `READY`, ticket/резервы/stock не меняются.
- [ ] **Ранний prepared:** задержать `inventory.reserved` для order-service и доставить `barista.drink-prepared` первым. Order сворачивает путь в `READY`, поздний reserved его не меняет.

### 9. Нет двойной компенсации

- [ ] Повторно ввести тот же `order.cancelled` с новым messageId после `RELEASED`: второй `inventory.released` не требуется, `onHand/reserved` не меняются.
- [ ] Повторно ввести `barista.drink-prepared` после `CONSUMED`: повторного уменьшения stock нет.
- [ ] На двух новых заказах ввести prepared/cancelled в противоположных порядках. В первом допустим `CONSUMED`, во втором `RELEASED`; в обоих каждый резерв имеет один терминальный статус, числа stock соответствуют ровно одному переходу, `RESERVED` после обоих событий не остаётся.

### 10. Поведение UI

- [ ] Оставить страницу открытой, изменить заказ через другой раздел: без навигации/«Обновить» содержимое не меняется; после refresh изменение видно.
- [ ] Остановить один бизнес-сервис и нажать refresh: отображается понятная ошибка без JSON; после запуска сервиса повторный refresh восстанавливает работу.
- [ ] Убедиться, что нет push/poll-индикаторов, outbox/inbox/logs/metrics/JSON editor, ручных операций с резервами, оплаты, выдачи и `COMPLETED`.

### 11. OrbStack Kubernetes и готовый chart

- [ ] Выбрать `orbstack` Docker context, запустить `orb start k8s`; выполнить подготовку reactor и последовательность `k8s:resource → spring-boot:build-image → k8s:helm` из D11. Проверить четыре локальных image с не-`latest` tags; в истории команд нет `k8s:build`/`k8s:push`.
- [ ] Выполнить `k8s:helm-lint`, `helm dependency build`, `helm lint`, `helm package` и `helm template` packaged chart. Проверить наличие `target/helm/coffeeshop-0.0.1-SNAPSHOT.tgz` и inventory из D12: **15 resources и ровно 6 Services** (`order-service`, `inventory-service`, `barista-service`, `coffeeshop-ui`, `kafka`, `postgresql`); generated `target/`, umbrella `charts/` и `Chart.lock` не попадают в git.
- [ ] Установить именно `.tgz` в новый namespace `coffeeshop-demo`; дождаться Kafka topic Job, PostgreSQL readyReplicas=1 и Available всех пяти Deployments. Сравнить `get pods,services,pvc` с D14: четыре apps, один Kafka, один `postgresql-0`, шесть Services, один PVC.
- [ ] Убедиться через `psql` в `postgresql-0`, что существуют только нужные три business DB в одном instance; каждый сервис имеет собственный JDBC database. Нет трёх PostgreSQL pods/StatefulSets/PVC.
- [ ] Открыть `http://localhost:30083` без port-forward/Ingress, выполнить Vaadin happy path до `READY` и отдельно отмену в `PREPARING` до prepared. Проверить `CONSUMED` для успеха и `RELEASED` для отмены без двойной компенсации.
- [ ] Создать заказ с активным barista deadline, не завершать тикет, удалить текущий order-service pod. После запуска replacement pod проверить, что исходный deadline срабатывает без нового полного интервала, заказ остаётся `CANCELLED`/`TIMEOUT`, компенсация одна.
- [ ] После созданного заказа удалить `postgresql-0`, дождаться готовности replacement и обновить UI. Заказ, тикет и резерв сохранились, три базы доступны; повторная инициализация не стёрла PVC.
- [ ] Не использовать Kafka pod recreation как persistence-проверку: `emptyDir` теряет records/offsets. Если брокер был пересоздан, выполнить полный clean reset namespace и повторный install, дождаться нового topic Job и Ready pods; повторить demo с чистого состояния вместо ожидания сохранения Kafka-данных.
- [ ] Выполнить `helm uninstall coffeeshop -n coffeeshop-demo` и `kubectl delete namespace coffeeshop-demo`. Проверить отсутствие namespace; понимать, что это намеренно удаляет demo PVC и данные.
