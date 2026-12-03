# Tasks

Checkbox-задачи разделов 1–5 выполняет coder. Отметка означает только завершённую реализацию с описанным статическим результатом. Coder не запускает Maven/тесты, не редактирует основные `openspec/specs/**` и не выполняет sync/archive. Все объективные проверки вынесены в отдельный этап tester после apply.

## 1. Reactor и новые Maven-координаты

- [x] 1.1 Переименовать `txbox-producer/txbox-producer-starter` в `txbox-producer-core-starter`, обновить artifactId/name/description и создать `txbox-producer-kafka-starter/pom.xml` с dependencies на core + `txbox-producer-kafka`. Ожидаемый результат: оба каталога существуют, старый каталог отсутствует, оба POM наследуют `txbox-producer`; промежуточные Maven-проверки не входят в задачу.
- [x] 1.2 Аналогично переименовать consumer starter в `txbox-consumer-core-starter` и создать `txbox-consumer-kafka-starter/pom.xml` с dependencies на core + `txbox-consumer-kafka`. Ожидаемый результат: оба каталога существуют, старый каталог отсутствует, POM наследуют `txbox-consumer` и не объявляют compatibility/relocation artifacts.
- [x] 1.3 Обновить `<modules>` в `txbox-producer/pom.xml` и `txbox-consumer/pom.xml`, module/dependencyManagement списки корневого `pom.xml`. Ожидаемый результат: reactor содержит ровно четыре новых starter artifact, удалённые artifactId отсутствуют; это часть атомарной серии 1.1–1.4 без промежуточного `mvn validate`.
- [x] 1.4 В той же атомарной серии переключить POM обоих RabbitMQ starters на новые core starters, а `txbox-full-example`, coffeeshop services parent и все остальные POM/examples — на новые Kafka starters; обновить module names в `amplicode.xml`. Ожидаемый результат: все ссылки используют новые artifacts с версиями из обновлённого dependencyManagement, старые artifact names отсутствуют во всех `pom.xml` и `amplicode.xml`.

## 2. Producer core/Kafka split

- [x] 2.1 В `txbox-producer-core-starter` оставить общие классы и удалить nested `OutboxAutoConfiguration.KafkaConfiguration`; вынести её в `KafkaOutboxAutoConfiguration` нового Kafka starter с прежними условиями и bean-method names. Ожидаемый результат: core main sources не импортируют `KafkaTemplate`, `KafkaOutboxPublisher` или txbox Kafka classes; Kafka-автоконфигурация расположена в новом module.
- [x] 2.2 Создать `KafkaOutboxProperties` с prefix `txbox.producer.kafka` и прежними полями/дефолтами, удалить Kafka-компонент из core `OutboxProperties`, поправить constructor call в `OutboxPollerTest`; удалить `txbox-producer-kafka` из core POM. Ожидаемый результат: общие и Kafka-properties разделены без изменения внешних YAML keys, core POM не ссылается на Kafka transport.
- [x] 2.3 Оставить в core imports только `OutboxEntityAutoConfiguration`/`OutboxAutoConfiguration`, создать Kafka imports только с `KafkaOutboxAutoConfiguration`, настроить `after = OutboxAutoConfiguration.class`; сохранить весь `db/changelog/producer/` в core без изменения содержимого и путей. Ожидаемый результат: imports содержат только назначенные классы, Liquibase XML имеют прежние classpath paths и changeset identity.
- [x] 2.4 Добавить лёгкие context/properties-тесты для core с пользовательским `OutboxPublisher`, существующих `txbox.producer.kafka.*`, дефолтов, выбора `DestinationResolver` и override `OutboxPublisher`. Ожидаемый результат: тестовые файлы содержат assertions на состав бинов, отсутствие Kafka у core и имена `outboxDestinationResolver`/`kafkaOutboxPublisher`; их запуск относится к tester.
- [x] 2.5 Обновить producer-разделы README: новые artifact names, транзитивность core, migration со старого artifact и новый класс Kafka-properties без изменения YAML keys. Ожидаемый результат: dependency examples и `txbox.producer.*` соответствуют новым POM/classes.

## 3. Consumer core/Kafka split

- [x] 3.1 Сократить core `InboxAutoConfiguration` до store/dispatcher/health/metrics, а `InboxProperties` — до `jpa`/`domainEventBasePackages` с реализацией `InboxConfiguration`; создать `KafkaInboxProperties` с prefix `txbox.consumer.kafka`, прежними дефолтами/валидацией и `KafkaConsumerConfiguration`. Ожидаемый результат: core main sources не импортируют consumer-kafka или Spring Kafka classes.
- [x] 3.2 Перенести `InboxKafkaListenerRegistrar` в Kafka starter без смены package/FQN, сузить его зависимость до `KafkaConsumerConfiguration`; создать `InboxKafkaAutoConfiguration` из Kafka bean-методов с прежними именами и `after = InboxAutoConfiguration.class`. Ожидаемый результат: Kafka starter объявляет `inboxListenerContainerFactory`, registrar, message handler factory и listener, endpoint id остаётся `inbox-listener`.
- [x] 3.3 Разнести dependencies и imports: core теряет `txbox-consumer-kafka` и Spring Kafka, Kafka starter получает core + `txbox-consumer-kafka`; core imports содержит только entity/common конфигурации, Kafka imports — только `InboxKafkaAutoConfiguration`. Ожидаемый результат: POM/imports статически соответствуют разделению без Kafka-ссылок у core.
- [x] 3.4 Оставить `InboxMetricsTest` и PostgreSQL-only `InboxMigrationTest` в core; перенести `IntegrationRetryableTest`, `TestContainersConfiguration`, `TestPing`, `FlakyPingListener` и их test dependencies в Kafka starter, обновить команду в комментарии. Ожидаемый результат: core POM не содержит Kafka/Kafka Testcontainers, перечисленные тестовые файлы существуют только в назначенных modules.
- [x] 3.5 Добавить context/properties-тесты для общих consumer-бинов, Kafka defaults/валидации пустого topic, concurrency/poll-timeout, имени `inboxListenerContainerFactory` и registrar. Ожидаемый результат: добавленные тесты содержат перечисленные assertions; их запуск, включая `InboxMigrationTest` и `IntegrationRetryableTest`, относится к tester.
- [x] 3.6 Обновить consumer-разделы README: новые Kafka coordinates, core transitive dependency, migration со старого artifact и разделение общих/Kafka properties при неизменных YAML keys. Ожидаемый результат: документированные dependency и команда Kafka IT указывают на `txbox-consumer-kafka-starter`.

## 4. RabbitMQ на общих core starters

- [x] 4.1 Удалить `RabbitMqInboxJpaAutoConfiguration` и его imports-строку; убрать из `RabbitMqInboxAutoConfiguration` общие store/dispatcher/adapter, оставив transport-only бины и добавив ordering после core `InboxAutoConfiguration`. Ожидаемый результат: удалённый класс и duplicate bean methods отсутствуют, imports содержит только `RabbitMqInboxAutoConfiguration`.
- [x] 4.2 Удалить duplicate `RabbitMqInboxProperties.domainEventBasePackages`, сохранив queue/exchange/DLX/retry properties; направить dispatcher на core `txbox.consumer.domain-event-base-packages`. Ожидаемый результат: `RabbitMqIntegrationTest` использует общий ключ, transport-specific properties и их bindings сохранены.
- [x] 4.3 Обновить `RabbitMqInboxAutoConfigurationTest` для явного подключения core автоконфигураций и assertions единственности store/dispatcher/health/metrics при сохранённых RabbitMQ bean names. Ожидаемый результат: тестовая конфигурация и assertions статически соответствуют core reuse, topology/retry/container checks не удалены; запуск относится к tester.
- [x] 4.4 Обновить RabbitMQ-раздел README: starters получают общие бины из core, Kafka не подключается, единый сканирование-key — `txbox.consumer.domain-event-base-packages`; описать migration недокументированного `txbox.consumer.rabbitmq.domain-event-base-packages`. Ожидаемый результат: YAML пример и migration note соответствуют коду.

## 5. Документация и delta specs

- [x] 5.1 Сверить всё дерево модулей, команды сборки/тестов и starter coordinates в README.md и AGENTS.md с итоговой структурой. Ожидаемый результат: старые artifact names отсутствуют в активных исходниках/POM/examples и документации, кроме явно помеченных migration-инструкций.
- [x] 5.2 При необходимости синхронизировать с реализацией только delta specs текущего change; не редактировать основные `openspec/specs/**`, `openspec/changes/archive/**` и активный `document-existing-behavior`. Ожидаемый результат: delta specs остаются источником последующего sync, основные specs и перечисленные changes не изменены в apply.

## Этап tester / final validation после apply — не checkbox-задачи coder

- **Reactor:** выполнить `mvn validate -DskipTests`; при необходимости локализации ошибок — точечный `mvn -pl <module> -am -DskipTests compile`. Ожидается отсутствие dependencies без версий и ошибок reactor resolution.
- **Producer:** выполнить `mvn -pl txbox-producer/txbox-producer-core-starter,txbox-producer/txbox-producer-kafka-starter -am test`. Ожидаются зелёные существующие и новые core/Kafka context/properties tests.
- **Consumer:** выполнить `mvn -pl txbox-consumer/txbox-consumer-core-starter,txbox-consumer/txbox-consumer-kafka-starter -am test` с Docker. Ожидаются зелёные context/properties tests, `InboxMigrationTest` и `IntegrationRetryableTest`.
- **RabbitMQ:** выполнить `mvn -pl txbox-producer/txbox-producer-rabbitmq-starter,txbox-consumer/txbox-consumer-rabbitmq-starter -am test` с Docker. Ожидаются сохранённые publisher confirms/exchange, listener retry/DLQ/topology и сквозной publish → consume.
- **Core dependencies:** для каждого core starter выполнить `mvn -pl <module> -am dependency:tree` и `mvn -pl <module> help:effective-pom`. Resolved tree целевого модуля и его фактический `<dependencies>` не должны содержать Kafka client, Spring Kafka, `txbox-kafka`, producer/consumer Kafka modules или удалённые starter artifacts; наследуемый `<dependencyManagement>` на отсутствие Kafka не проверяется.
- **RabbitMQ dependencies:** для обоих RabbitMQ starters выполнить те же команды с `-am`. Resolved tree должен содержать соответствующий core starter и не содержать Kafka dependencies во всех scopes; фактический `<dependencies>` effective POM не должен содержать Kafka или старые starters; наследуемый `<dependencyManagement>` не учитывается.
- **Kafka dependencies:** для обоих Kafka starters выполнить `mvn -pl <module> -am dependency:tree`. Resolved tree каждого целевого starter должен транзитивно содержать core + существующий transport module; старые artifactId должны отсутствовать в modules/dependencyManagement/dependency tree.
- **Полная приёмка:** выполнить `mvn clean install` с Docker без пропуска Testcontainers. Ожидаются зелёный весь реактор, выполненные Kafka/RabbitMQ интеграционные тесты и успешно собранные/протестированные examples.
- **Финальный diff/docs/OpenSpec:** проверить отсутствие compatibility-фасадов, старых каталогов, изменений transport semantics и Liquibase XML content; проверить docs/references, неизменность основных specs, archive и `document-existing-behavior` во время apply; выполнить `openspec validate split-core-and-kafka-starters`.

Tester сообщает отдельный итоговый **PASS/FAIL** по перечисленным проверкам. Checkbox-отметки coder сами по себе не являются доказательством зелёной сборки или поведенческой совместимости.

## Workflow follow-up — только пользователь после PASS

- Отдельно запустить `openspec-sync-specs`, чтобы перенести delta specs текущего change в основные specs.
- После успешного sync отдельно запустить `openspec-archive-change`; эти действия не входят в apply-задачи coder.
