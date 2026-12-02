# Design

## Context

См. proposal.md — Why. Аудит выполнен без изменения исходников: idea_lint_files обработал 161 Java-файл из всех 21 модулей в 9 батчах; idea_get_file_problems повторно проверил пять ключевых файлов. Затем вручную просмотрены связанные контракты, реализации, вызовы, тесты и примеры. target/, generated и vendor не входили в проверку.

IDE-предупреждения об отсутствующем DataSource/JPA-таблицах, Spring-автовайринге автоконфигураций, reflection-«неиспользуемости» handler'ов и Spring-managed Testcontainers не считались находками без подтверждения кодом. Публичные методы не предлагается удалять только из-за отсутствия внутренних вызовов.

## Goals / Non-Goals

**Goals:**

- Оставить один источник истины там, где дублирование уже породило разную семантику.
- Устранить локальные запахи минимальными diff'ами и проверяемыми тестами.
- Явно отделить правки без смены контракта от двух решений, влияющих на семантику или source-совместимость.

**Non-Goals:**

- Не менять инварианты и задокументированные ограничения из AGENTS.md и README.
- Не вводить новые зависимости, слои, DTO, интерфейсы или общий refactoring «на вырост».
- Не удалять публичный fallback eventType, неиспользуемый конфигурационный ключ и публичные convenience-методы только по IDE-предупреждению.
- Не удалять пустой публичный TxBoxKafkaAutoConfiguration в этом change: класс не зарегистрирован как автоконфигурация, но его удаление — отдельный вопрос бинарной совместимости.

## Подтверждённые находки

Приоритет: **high** — заметный риск дрейфа контракта/реализации; **medium** — локальный технический долг с понятной стоимостью; **low** — безопасная локальная чистка. Всего: **12 находок: 3 high, 4 medium, 5 low**.

### H1 — два несогласованных пути Kafka ConsumerRecord → InboxMessage

- **Место:** txbox-kafka/src/main/java/io/txbox/kafka/converter/InboxMessageKafkaConverter.java:28-56 (convert) и txbox-consumer/txbox-consumer-kafka/src/main/java/io/txbox/consumer/kafka/listener/InboxKafkaListener.java:48-67,87-107.
- **Доказательство:** listener дублирует headers/messageId/source/eventType/timestamps, но вызывает из converter только extractHeaders; других вызовов convert() нет. При malformed UUID converter бросает исключение, listener делает fallback по позиции; receivedAt — Instant.now() у converter и timestamp записи у listener.
- **Влияние:** исправление одного пути не меняет другой; публичный converter и реальный listener обещают разное поведение.
- **Минимальная рекомендация:** сохранить текущее поведение listener как compatibility baseline, перенести его в существующий convert() и вызывать converter из listener. Сначала зафиксировать valid/missing/malformed UUID и timestamps тестами; не создавать второй mapper.

### H2 — producer-стартер обходит OutboxStore и зависит от JPA

- **Место:** txbox-core/src/main/java/io/txbox/core/store/MessageStore.java:9-15; txbox-producer/txbox-producer-api/src/main/java/io/txbox/producer/api/OutboxStore.java:19; txbox-producer/txbox-producer-starter/src/main/java/io/txbox/producer/starter/config/OutboxAutoConfiguration.java:44-46,54-56,68-71,83-86; health/OutboxHealthIndicator.java:3,20; metrics/OutboxMetrics.java:5,27; maintenance/OutboxMaintenance.java:3,21 (последние три — в том же каталоге starter/src/main/java/io/txbox/producer/starter/).
- **Доказательство:** Javadoc утверждает, что оба store наследуют MessageStore, но OutboxStore этого не делает. Health/metrics требуют getStats() через конкретный JpaOutboxStore; maintenance тоже связан с ним. Default JPA-бин объявлен без @ConditionalOnMissingBean(OutboxStore.class).
- **Влияние:** контракт хранилища не заменяем без JPA, а модуль стартера знает детали реализации; кастомный store приводит к конфликту или обходу бинов.
 - **Минимальная рекомендация:** сделать OutboxStore extends MessageStore<OutboxMessage>, использовать OutboxStore в четырёх классах и добавить условие на default JPA-бин. В OutboxHealthIndicator, OutboxMetrics и OutboxMaintenance добавить конструкторы OutboxStore, но сохранить прежние public-конструкторы JpaOutboxStore как делегирующие overloads. Для health/maintenance заменить Lombok @RequiredArgsConstructor на явные конструкторы, чтобы контролировать обе JVM-сигнатуры. Не вводить отдельный stats-интерфейс.
 - **Риск source-совместимости:** **BREAKING** для внешних реализаций OutboxStore: им потребуется реализовать уже существующие методы MessageStore. Изменение изолировать отдельным коммитом и явно отметить в итоговом описании.
 - **Риск binary-совместимости:** замена параметра JpaOutboxStore на OutboxStore без overload изменила бы JVM-дескрипторы трёх публичных конструкторов; старые скомпилированные вызовы получили бы NoSuchMethodError. Старые дескрипторы сохраняются делегирующими overloads и проверяются reflection-тестом или javap после компиляции.

### H3 — реализация OutboxPublisher нарушает собственный no-throw контракт

- **Место:** txbox-producer/txbox-producer-api/src/main/java/io/txbox/producer/api/OutboxPublisher.java:5-10; txbox-producer/txbox-producer-kafka/src/main/java/io/txbox/producer/kafka/KafkaOutboxPublisher.java:49-54; txbox-producer/txbox-producer-rabbitmq/src/main/java/io/txbox/producer/rabbitmq/RabbitMqOutboxPublisher.java:63-70. Требование также зафиксировано в openspec/specs/rabbitmq-outbox/spec.md.
- **Доказательство:** resolve destination и conversion выполняются до try; их runtime-исключения не превращаются в PublishOutcome, хотя контракт гарантирует отсутствие исключений.
- **Влияние:** один источник ошибок имеет две несогласованные модели обработки; прямой вызов publisher'а ведёт себя иначе заявленного.
- **Минимальная рекомендация:** включить resolve/conversion/send в существующую классификацию исходов. Ошибки маршрутизации/конвертации считать Fatal, сохранить текущие Retryable для broker/timeout/interrupt; добавить тесты с падающим DestinationResolver для обоих publisher'ов. Спецификацию не менять.

### M1 — API, deprecated и marked for removal, остаются в production и тестах

- **Место:** txbox-producer/txbox-producer-rabbitmq/src/main/java/io/txbox/producer/rabbitmq/RabbitMqOutboxPublisher.java:74-76,91; txbox-consumer/txbox-consumer-rabbitmq-starter/src/test/java/io/txbox/consumer/rabbitmq/starter/config/RabbitMqInboxAutoConfigurationTest.java:18,102,124; txbox-consumer/txbox-consumer-api/src/main/java/io/txbox/consumer/util/ProcessingOutcomeClassifier.java:5,31.
- **Доказательство:** IDEA MarkedForRemoval подтверждает Confirm.isAck/getReason и ListenerExecutionFailedException; Deprecation подтверждает DeadlockLoserDataAccessException.
- **Влияние:** ближайшее обновление зависимостей превратит долг в ошибки сборки; deprecated test API скрывает актуальный тип ошибки контейнера.
- **Минимальная рекомендация:** перейти на supported equivalents текущих версий Spring AMQP/Spring DAO без изменения исходов ack/nack и retry/fatal; удалить устаревший shortcut-комментарий. Проверки — существующие publisher/context/dispatcher-тесты плюс точечный тест классификации deadlock.

### M2 — executor OutboxPoller не закрывается, interrupt теряется

- **Место:** txbox-producer/txbox-producer-starter/src/main/java/io/txbox/producer/starter/polling/OutboxPoller.java:32,44-46,63-83.
- **Доказательство:** executor создаётся на весь срок жизни бина, но класс не имеет close/destroy; общий catch (Exception) превращает InterruptedException из Future.get() в Retryable без восстановления флага.
- **Влияние:** fixed pool может переживать контекст при перезапусках/тестах; отмена и завершение приложения хуже управляемы.
 - **Минимальная рекомендация:** реализовать стандартный AutoCloseable с закрытием executor, отдельно восстанавливать interrupt при ожидании future и semaphore.acquire(). Не менять claim/publish/applyOutcomes и их транзакции. Кроме close/reclose/interrupt добавить coordinated unit-тест на latches: close() запускается во время активной публикации и не завершается до освобождения publisher; после освобождения активная задача завершается, затем executor закрывается.

### M3 — примеры и Javadoc расходятся с правилом явного eventType

- **Место:** txbox-examples/txbox-full-example/src/main/java/com/somecompany/examples/event/OrderEvents.java:12,19; txbox-core/src/main/java/io/txbox/core/event/DomainEvent.java:13-24; txbox-core/src/main/java/io/txbox/core/event/DomainEventScanner.java:25-38; txbox-producer/txbox-producer-starter/src/main/java/io/txbox/producer/starter/template/OutboxTemplate.java:18-25,44-46,77-80; txbox-consumer/txbox-consumer-api/src/main/java/io/txbox/consumer/dispatcher/InboxEventDispatcher.java:64-67.
- **Доказательство:** production-пример использует @DomainEvent без имени, а Javadoc подаёт это как основной сценарий, хотя проектный инвариант требует явный уникальный eventType.
- **Влияние:** пример учит создавать нестабильные wire-имена, а документация противоречит согласованному контракту.
- **Минимальная рекомендация:** задать в full-example явные имена OrderCreated и OrderChangeStatus — это сохраняет текущий wire-формат и совпадает с handler'ами. В Javadoc показывать явное имя, описывая fallback только как поддерживаемое legacy-поведение. Сам fallback и его тестовые fixtures не удалять.

### M4 — scheduled-метрики inbox скрывают все ошибки

- **Место:** txbox-consumer/txbox-consumer-starter/src/main/java/io/txbox/consumer/starter/metrics/InboxMetrics.java:20-31.
- **Доказательство:** catch (Exception) содержит только комментарий Ignore; ошибка getStats() или registry не оставляет ни сообщения, ни cause.
- **Влияние:** метрики могут молча исчезнуть, диагностика откладывается до проверки БД вручную.
- **Минимальная рекомендация:** оставить некритичность метрик, но логировать предупреждение с cause через существующий logging-стек. Не добавлять retry, новый scheduler или собственный error handler.

### L1 — транспортные и observability Javadoc устарели

- **Место:** txbox-consumer/txbox-consumer-api/src/main/java/io/txbox/consumer/outcome/ProcessingOutcome.java:8-11,28-46; annotation/InboxEventHandler.java:13-18,25-26; model/InboundEventContext.java:8-20 (оба в том же module/parent); txbox-producer/txbox-producer-starter/src/main/java/io/txbox/producer/starter/metrics/OutboxMetrics.java:21-22; txbox-core/src/main/java/io/txbox/core/event/DomainEventScanner.java:107-124.
- **Доказательство:** ProcessingOutcome описывает только Kafka commit/NACK; handler ссылается только на Kafka и несуществующий fromThrowable; context обещает partition/offset, которых нет в record; OutboxPoller не регистрирует заявленные counters; 18 строк SchemaRegistry-TODO описывают несуществующий design внутри scan().
- **Влияние:** контракты вводят в заблуждение, а объёмный TODO маскирует реальную логику.
- **Минимальная рекомендация:** описать общие и transport-specific исходы без смены кода, удалить ложные ссылки и speculative TODO из метода. Не создавать взамен новую подсистему документации.

### L2 — подтверждённые IDEA неиспользуемые imports и loggers

- **Представители:** InboxKafkaListener.java:13, KafkaOutboxPublisher.java:27, RabbitMqOutboxPublisher.java:37, OutboxMetrics.java:24.
- **Полный список файлов:** txbox-consumer/txbox-consumer-kafka/src/main/java/io/txbox/consumer/kafka/listener/InboxKafkaListener.java; txbox-producer/txbox-producer-kafka/src/main/java/io/txbox/producer/kafka/KafkaOutboxPublisher.java; txbox-producer/txbox-producer-rabbitmq/src/main/java/io/txbox/producer/rabbitmq/RabbitMqOutboxPublisher.java; txbox-producer/txbox-producer-starter/src/main/java/io/txbox/producer/starter/metrics/OutboxMetrics.java; txbox-examples/txbox-full-example/src/main/java/com/somecompany/examples/entites/AbstractEntity.java; txbox-examples/txbox-coffeeshop-example/txbox-coffeeshop-domain/src/main/java/io/coffeeshop/core/event/OrderEvents.java; txbox-examples/txbox-coffeeshop-example/txbox-coffeeshop-services/txbox-coffeeshop-order-service/src/main/java/io/coffeeshop/order/OrderServiceApplication.java; txbox-examples/txbox-coffeeshop-example/txbox-coffeeshop-services/txbox-coffeeshop-order-service/src/main/java/io/coffeeshop/order/listener/OrderInboxListener.java; txbox-examples/txbox-coffeeshop-example/txbox-coffeeshop-services/txbox-coffeeshop-order-service/src/main/java/io/coffeeshop/order/entity/MenuItemEntity.java; txbox-examples/txbox-coffeeshop-example/txbox-coffeeshop-services/txbox-coffeeshop-barista-service/src/main/java/io/coffeeshop/barista/BaristaServiceApplication.java; txbox-examples/txbox-coffeeshop-example/txbox-coffeeshop-services/txbox-coffeeshop-barista-service/src/main/java/io/coffeeshop/barista/listener/BaristaInventoryListener.java; txbox-examples/txbox-coffeeshop-example/txbox-coffeeshop-services/txbox-coffeeshop-inventory-service/src/main/java/io/coffeeshop/inventory/InventoryServiceApplication.java.
- **Влияние:** шум скрывает полезные предупреждения; неиспользуемый @Slf4j создаёт ложное ожидание логирования.
- **Минимальная рекомендация:** удалить только подтверждённые unused imports/annotations вместе с уже затрагиваемыми файлами; не делать общий reformat и не трогать reflection-handler unused warnings.

### L3 — локальный мёртвый код в примерах

- **Место:** txbox-examples/txbox-coffeeshop-example/txbox-coffeeshop-services/txbox-coffeeshop-inventory-service/src/main/java/io/coffeeshop/inventory/repository/IngredientRepository.java:6; entity/IngredientEntity.java:34-44 (в том же inventory-service); txbox-examples/txbox-coffeeshop-example/txbox-coffeeshop-services/txbox-coffeeshop-order-service/src/main/java/io/coffeeshop/order/entity/MenuItemEntity.java:53-61; order/repository/MenuItemRepository.java:14 (в том же order-service).
- **Доказательство:** перечисленные repository/factory/mapping/query не имеют вызовов. Удаление MenuItemEntity.toDomain() также устраняет дублирование conversion в price() (:59 и :73-75).
- **Влияние:** читатель поддерживает альтернативные пути, которых приложение не использует.
- **Минимальная рекомендация:** удалить перечисленные элементы и ставшие ненужными imports после повторного usage-поиска; JPA-сущность справочника и Liquibase-схему оставить. Не распространять удаление на публичный core API.

### L4 — Docker-тесты зависят от latest

- **Место:** txbox-examples/txbox-full-example/src/test/java/com/somecompany/examples/configuration/TestContainersConfiguration.java:16,25; txbox-consumer/txbox-consumer-starter/src/test/java/io/txbox/consumer/starter/integration/TestContainersConfiguration.java:23,32; integration/InboxMigrationTest.java:129 и IntegrationRetryableTest.java:54-55 (в том же starter); txbox-consumer/txbox-consumer-rabbitmq-starter/src/test/java/io/txbox/consumer/rabbitmq/starter/integration/RabbitTestContainersConfiguration.java:22.
- **Доказательство:** четыре PostgreSQL- и два Kafka-образа используют latest; README фиксирует PostgreSQL 17, но тесты его не фиксируют.
- **Влияние:** один и тот же коммит со временем запускается на другой БД/брокере, падения не воспроизводимы.
- **Минимальная рекомендация:** закрепить существующие совместимые теги PostgreSQL 17.x и Apache Kafka в этих четырёх файлах, обновить упоминания в Javadoc. Не добавлять общий image-registry и не запускать полный Docker-прогон ради плана.

### L5 — тесты содержат устаревшие сценарии и слабые assertion-паттерны

 - **Место:** txbox-examples/txbox-coffeeshop-example/txbox-coffeeshop-domain/src/test/java/io/coffeeshop/core/domain/OrderTest.java:108-112; txbox-consumer/txbox-consumer-kafka/src/test/java/io/txbox/consumer/kafka/listener/RetryableLossTest.java:20-35,65-71; txbox-consumer/txbox-consumer-starter/src/test/java/io/txbox/consumer/starter/integration/IntegrationRetryableTest.java:40-50; txbox-rabbitmq/src/test/java/io/txbox/rabbitmq/converter/RabbitConvertersTest.java:52-59,67-88; txbox-consumer/txbox-consumer-api/src/test/java/io/txbox/consumer/dispatcher/InboxEventDispatcherTest.java:202-213.
 - **Доказательство:** тест про order status назван как stock reservation и создаёт unused ready; RetryableLossTest утверждает, что проверяет текущий bug, хотя asserts требуют уже исправленное поведение; IntegrationRetryableTest описывает Retryable как возврат без исключения, тогда как InboxKafkaListener.java:159-166 его бросает; Optional-тесты повторно используют get(); каждый dispatcher-тест создаёт AnnotationConfigApplicationContext без закрытия.
- **Влияние:** комментарии противоречат проверке, assertion менее выразителен, ресурсы тестового контекста накапливаются.
 - **Минимальная рекомендация:** переименовать тест и удалить unused variable, переформулировать оба Retryable-описания как regression-сценарии прежнего дефекта без смены assertions и поведения тестов, перейти на AssertJ Optional assertions и закрывать context в @AfterEach. Не объединять тестовые классы и не строить общий test framework.

## Decisions

1. **Использовать существующие контракты как места устранения дублирования.** H1 решается в InboxMessageKafkaConverter, H2 — в OutboxStore; новые mapper/stats-интерфейсы не нужны. Альтернатива «оставить два пути и синхронизировать тестами» сохраняет двойную работу и отклонена.
2. **Сохранять наблюдаемые wire- и listener-семантики.** Для H1 baseline — текущий listener, для M3 — текущие строки eventType. Альтернатива выбрать более «правильные» значения одновременно с чисткой создала бы скрытое поведенческое изменение.
3. **Сначала независимые локальные коммиты, затем H1 и H2 по одному.** Это позволяет откатить рискованный пункт без потери быстрых улучшений. Общий большой refactoring-коммит отклонён.
4. **Проверять поведение минимальными тестами рядом с изменением.** Для ресурсов/прерывания нужен unit-тест, для документации и unused imports достаточно compile/lint. Полный Docker-запуск не обязателен; pinned-теги проверяются на существование и совместимость, а остаточный runtime-риск фиксируется.

## Risks / Trade-offs

- **[H1: нечаянно выбрать семантику неиспользуемого converter]** → сначала characterization-тесты listener, затем перенос без изменения baseline.
 - **[H2: внешние OutboxStore перестанут компилироваться]** → отдельный явно помеченный коммит; wire/DB-миграций нет, rollback — revert этого коммита.
 - **[H2: NoSuchMethodError из-за смены JVM-дескрипторов конструкторов]** → сохранить старые JpaOutboxStore-конструкторы как делегирующие overloads; reflection-тест или javap подтверждает оба варианта для каждого из трёх классов.
- **[H3/M1: другая классификация исключения после смены API]** → тесты ack/nack, resolver failure, retry/fatal и deadlock до/после правки.
 - **[M2: закрытие executor во время активной публикации]** → close вызывается Spring при destroy после остановки scheduler; coordinated unit-тест на latches подтверждает, что close ждёт активную задачу и не завершается преждевременно; повторный close и interrupt проверяются отдельно.
- **[L4: pinned-тег недоступен или несовместим]** → проверить существование тега и поддержку Testcontainers до замены; не выбирать Kafka-тег по номеру Spring Kafka.
- **[Более строгий lint останется с environment-предупреждениями]** → закрывать только перечисленные подтверждённые паттерны, не отключать глобально JPA/Spring inspections.

## Migration Plan

Миграция данных и развёртывание не требуются: это библиотека без схемных и wire-изменений. Применять независимыми коммитами: M/L → H3 → H1 → H2; после каждого запускать указанную в tasks проверку. Откат — revert соответствующего коммита; для H2 достаточно вернуть прежний интерфейс и четыре зависимости стартера.
