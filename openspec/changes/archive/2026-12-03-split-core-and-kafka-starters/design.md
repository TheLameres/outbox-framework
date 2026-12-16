# Design

## Context

Текущие starter-модули содержат и общие бины, и Kafka-конфигурацию. `OutboxAutoConfiguration` включает nested `KafkaConfiguration`, а `InboxAutoConfiguration` — listener/container/registrar; `InboxProperties` реализует Kafka-интерфейс. `txbox-producer-rabbitmq-starter` зависит от старого producer starter, а `txbox-consumer-rabbitmq-starter` сам регистрирует JPA store/dispatcher и отдельный JPA customizer. Outbox changelog находится в producer starter, inbox changelog уже находится в `txbox-consumer-jpa`.

Ограничения: Java package names и transport semantics сохраняются; `InboxKafkaListener` и `KafkaOutboxPublisher` остаются в существующих transport modules. Основные требования — в дельтах `starter-autoconfiguration`, `consumer-packaging`, `outbox-storage`.

## Goals / Non-Goals

**Goals:**

- Получить четыре явных starter-артефакта с односторонними зависимостями `Kafka starter → core starter` и `RabbitMQ starter → core starter`.
- Переместить существующий код и тесты с минимальными правками, не дублируя transport-neutral consumer-конфигурацию.
- Сохранить documented property keys, дефолты, bean/endpoint names и Liquibase resource paths.

**Non-Goals:**

- Не создавать общий transport SPI, parent starter, compatibility/relocation artifacts или новые условия включения поллера/listener.
- Не перемещать реализации `InboxKafkaListener`, `KafkaOutboxPublisher`, `InboxRabbitListener`, `RabbitMqOutboxPublisher` из их текущих transport modules.
- Не менять содержимое Liquibase XML, схему БД и существующие transport-specific properties RabbitMQ.

## Decisions

### D1. Старые каталоги становятся core starters, Kafka starters создаются минимальными

Каталоги `txbox-producer-starter` и `txbox-consumer-starter` переименовываются в `txbox-producer-core-starter` и `txbox-consumer-core-starter` (`git mv`), их artifactId/name/description обновляются. Это сохраняет историю и расположение большей части классов. Новые `txbox-producer-kafka-starter` и `txbox-consumer-kafka-starter` содержат только Kafka-часть, POM и `AutoConfiguration.imports`.

Альтернатива — переименовать старые каталоги в Kafka starters и создать core заново — отклонена: она требует перемещать больше общих классов, resources и тестов.

| Starter | Основные TxBox dependencies |
|---|---|
| `txbox-producer-core-starter` | `txbox-producer-jpa` (которая уже даёт api/core/jpa) |
| `txbox-producer-kafka-starter` | `txbox-producer-core-starter`, `txbox-producer-kafka` |
| `txbox-consumer-core-starter` | `txbox-consumer-api`, `txbox-consumer-jpa` |
| `txbox-consumer-kafka-starter` | `txbox-consumer-core-starter`, `txbox-consumer-kafka` |
| `txbox-producer-rabbitmq-starter` | `txbox-producer-rabbitmq`, `txbox-producer-core-starter` вместо старого starter |
| `txbox-consumer-rabbitmq-starter` | `txbox-consumer-rabbitmq`, `txbox-consumer-core-starter` вместо прямой `txbox-consumer-jpa` |

Kafka client/Spring Kafka остаются только в ветке Kafka transport. Test-scope Kafka dependencies также не переносятся в core или RabbitMQ starters.

### D2. Java packages не переименовываются

Все переносимые классы сохраняют текущие packages `io.txbox.producer.starter...` и `io.txbox.consumer.starter...`, даже при переносе в Kafka starter. Новые автоконфигурации/properties размещаются в уже существующих `...starter.config` packages. Это исключает массовую правку imports и сохраняет FQN регистратора и общих классов; проект не использует JPMS, поэтому разделение package по двум jar не создаёт module-path ограничения.

Альтернатива с packages `...kafka.starter...` логична по названию, но увеличивает diff и ломает FQN без функциональной выгоды.

### D3. Карта перемещений producer

| Назначение | Состав |
|---|---|
| `txbox-producer-core-starter` | `OutboxEntityAutoConfiguration`; `OutboxAutoConfiguration` без nested `KafkaConfiguration`; `OutboxProperties` без nested `Kafka`; `OutboxTemplate`; `OutboxPoller`; `OutboxSchedulerManager`; `OutboxMaintenance`; health; metrics |
| `txbox-producer-kafka-starter` | новый `KafkaOutboxAutoConfiguration` из nested `KafkaConfiguration`; новый `KafkaOutboxProperties`; imports-файл с одной Kafka-автоконфигурацией |
| core resources | весь `src/main/resources/db/changelog/producer/` переносится вместе со старым каталогом без изменения байтов, имён и include paths |
| core tests | `OutboxPollerTest`; его constructor call укорачивается на удалённый Kafka-параметр |
| Kafka tests | лёгкие ApplicationContextRunner/properties-тесты для маршрутизации, override `OutboxPublisher` и регистрации Kafka-бинов |

`KafkaOutboxAutoConfiguration` сохраняет `@ConditionalOnClass(KafkaTemplate.class)`, оба `@ConditionalOnMissingBean` и имена методов `outboxDestinationResolver` / `kafkaOutboxPublisher`. Он применяется после `OutboxAutoConfiguration`; `RabbitMqOutboxAutoConfiguration` сохраняет текущее `before = OutboxAutoConfiguration.class`, теперь ссылаясь на класс из core jar.

### D4. Карта перемещений consumer

| Назначение | Состав |
|---|---|
| `txbox-consumer-core-starter` | `InboxEntityAutoConfiguration`; `InboxAutoConfiguration` только с `inboxStore`, `inboxEventDispatcher`, health и metrics; `InboxProperties` только с `jpa` и `domainEventBasePackages`; health; metrics |
| `txbox-consumer-kafka-starter` | новый `InboxKafkaAutoConfiguration` с `inboxKafkaListener`, `inboxListenerContainerFactory`, `kafkaMessageHandlerMethodFactory`, `inboxKafkaListenerRegistrar`; существующий `InboxKafkaListenerRegistrar`; новый `KafkaInboxProperties`; imports-файл |
| core tests | `InboxMetricsTest`; `InboxMigrationTest` с PostgreSQL-only Testcontainers dependencies и прежним exclusion transport-neutral `InboxAutoConfiguration` |
| Kafka tests | `IntegrationRetryableTest`, `TestContainersConfiguration`, `TestPing`, `FlakyPingListener`; test-scope PostgreSQL/Kafka/Testcontainers/Awaitility dependencies переезжают с ними |

Реализация `InboxKafkaListener` остаётся в `txbox-consumer-kafka`. `InboxKafkaAutoConfiguration` применяется после core `InboxAutoConfiguration`; имена всех существующих bean-методов и endpoint id `inbox-listener` сохраняются.

### D5. Properties разделяются по prefix без изменения внешних ключей

- `OutboxProperties` остаётся `@ConfigurationProperties("txbox.producer")`, но содержит только `enabled`, `polling`, `retry`, `maintenance` и реализует текущие общие сценарии.
- `KafkaOutboxProperties` использует `@ConfigurationProperties("txbox.producer.kafka")` и содержит существующие `routing`, `topicSuffix`, `fixedTopic`, `topicByEventType`.
- `InboxProperties` остаётся `@ConfigurationProperties("txbox.consumer")`, содержит `jpa`, `domainEventBasePackages` и напрямую реализует transport-neutral `InboxConfiguration`.
- `KafkaInboxProperties` использует `@ConfigurationProperties("txbox.consumer.kafka")`, содержит `topic`, `groupId`, `concurrency`, `pollTimeoutMs` с прежней валидацией и реализует `KafkaConsumerConfiguration`.
- `InboxKafkaListenerRegistrar` сужает зависимость с `KafkaInboxConfiguration` до `KafkaConsumerConfiguration`, поскольку использует только `topic/groupId`. Существующий `KafkaInboxConfiguration` из transport module не удаляется: это отдельное публичное API, не мешающее разделению.

Для RabbitMQ единственным ключом сканирования становится уже документированный и используемый интеграционным тестом `txbox.consumer.domain-event-base-packages`; дублирующее поле `RabbitMqInboxProperties.domainEventBasePackages` удаляется. Transport-specific prefix `txbox.consumer.rabbitmq` и его queue/exchange/retry keys не меняются.

### D6. RabbitMQ consumer оставляет только transport-часть

Из `RabbitMqInboxAutoConfiguration` удаляются `inboxStore`, `inboxEventDispatcher` и private adapter `InboxConfiguration`; dispatcher создаёт core из `InboxProperties`. Удаляются `RabbitMqInboxJpaAutoConfiguration` и его строка в imports. RabbitMQ-конфигурация сохраняет listener, `inboxRabbitListenerContainerFactory`, `rabbitMessageHandlerMethodFactory`, registrar, exchange/queue/DLX/DLQ/bindings и retry interceptor без изменения их тел и bean names; она применяется после core `InboxAutoConfiguration`.

`RabbitMqInboxAutoConfigurationTest` явно добавляет core автоконфигурации в `AutoConfigurations.of(...)`: ApplicationContextRunner не эмулирует транзитивное автоматическое подключение jar сам. Тесты дополнительно проверяют единственность общих бинов, прежние topology/retry assertions и отсутствие Kafka types.

### D7. Coder реализует, tester проверяет

Coder выполняет только checkbox-задачи реализации: код, POM, resources, тесты и документацию меняются с ожидаемым статическим результатом. Coder MUST NOT запускать Maven/тесты и MUST NOT редактировать основные `openspec/specs/**`; его отметки означают только завершение реализации, а не зелёный build. При необходимости синхронизируются только delta specs текущего change.

После apply отдельный tester выполняет все объективные проверки и выносит собственный PASS/FAIL:

1. ApplicationContextRunner-тесты проверяют состав/единственность бинов, property binding/defaults/validation и сохранённые bean names для core, Kafka и RabbitMQ.
2. `mvn -pl <module> -am dependency:tree` разрешает новые artifacts через reactor без предварительного install; resolved tree целевого модуля проверяется на отсутствие `org.apache.kafka:kafka-clients`, Spring Kafka, `txbox-kafka`, `txbox-producer-kafka`, `txbox-consumer-kafka` и удалённых starter artifacts. `help:effective-pom` используется только для фактического `<dependencies>` модуля: законный наследуемый корневой `<dependencyManagement>` с Kafka modules в проверку отсутствия не входит. Для Kafka starters resolved tree подтверждает наличие core + transport module.
3. Существующие Kafka и RabbitMQ Testcontainers-тесты остаются в соответствующих modules; полный `mvn clean install` запускается tester с Docker. Поиск старых artifact names охватывает POM, examples, README/AGENTS, `amplicode.xml` и delta specs, исключая `target/`, архивные changes, активный `document-existing-behavior` и основные specs до sync.

Основные specs во время реализации не меняются. После PASS оркестратор предлагает пользователю отдельно запустить `openspec-sync-specs`, затем `openspec-archive-change`; это ручные workflow-действия пользователя, а не задачи coder. Архивные change-артефакты и активный `document-existing-behavior` не переписываются.

## Risks / Trade-offs

- [Прямые пользователи `OutboxProperties.kafka()` или `InboxProperties.kafka()` потеряют source/binary compatibility] → Это часть **BREAKING** замены artifacts; README фиксирует новые Kafka properties classes, а binding-тесты доказывают неизменность YAML keys и дефолтов.
- [Configuration properties bean у Kafka-секции получит новое generated bean name] → Не полагаться на generated properties bean names; сохранить все функциональные bean names (`inboxListenerContainerFactory`, publisher, registrar и др.) и проверить их контекстными тестами.
- [Неверный порядок автоконфигураций создаст дубликаты или не найдёт publisher/dispatcher] → Явные `before/after`, сохранение `@ConditionalOnMissingBean`, ApplicationContextRunner для каждой комбинации и полные контекстные IT.
- [Удаление дублирующего RabbitMQ-поля `txbox.consumer.rabbitmq.domain-event-base-packages` затронет недокументированное использование] → README и specs фиксируют единый общий ключ `txbox.consumer.domain-event-base-packages`; миграция — перенести значение на уровень выше, без отдельного compatibility-адаптера.
- [Перенос Liquibase resources может изменить filepath и повторно применить changesets] → Перемещать каталог как есть, не редактировать XML; сравнить содержимое и пути до/после, прогнать существующие migration/IT на PostgreSQL.
- [Kafka может вернуться через test-scope или косвенную зависимость примеров] → Проверять полные dependency trees каждого core/RabbitMQ starter, а не только прямые POM dependencies; полный реакторный build ловит неверные ссылки.
- [Параллельный active change `polish-code-quality` ссылается на старые пути и может конфликтовать при реализации] → Перед apply сверить рабочее дерево; его плановые артефакты не переписывать, конфликты разрешать в коде без изменения этого дизайна.

## Migration Plan

1. В одной атомарной реализационной серии переименовать старые modules в core, добавить Kafka modules, обновить reactor/dependencyManagement и все POM-ссылки RabbitMQ/examples; промежуточный `mvn validate` до завершения серии не запускать.
2. Перенести классы/resources/tests по D3–D6 и обновить README/AGENTS; coder не запускает Maven/тесты. Reactor validate, compile и остальные проверки выполняются только на этапе tester после завершения apply.
3. Kafka-пользователи заменяют `txbox-producer-starter` → `txbox-producer-kafka-starter` и `txbox-consumer-starter` → `txbox-consumer-kafka-starter`; отдельная dependency на core не нужна. RabbitMQ-пользователи сохраняют прежние coordinates.
4. Пользователь, использовавший недокументированный `txbox.consumer.rabbitmq.domain-event-base-packages`, переносит его в `txbox.consumer.domain-event-base-packages`; остальные documented YAML keys не меняются.
5. Откат выполняется возвратом всего реакторного diff на старые modules; миграционного отката БД не требуется, поскольку Liquibase resources и changesets не меняются.
