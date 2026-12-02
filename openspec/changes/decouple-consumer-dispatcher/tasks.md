# Tasks

## 1. Перенос нейтральных классов в txbox-consumer-api (D1, D2)

- [x] 1.1 Добавить в `txbox-consumer-api/pom.xml` compile-зависимости: `org.springframework:spring-tx` (нужен `org.springframework.dao.*` классификатора) и Jackson 3 databind (`tools.jackson`, нужен `ObjectMapper` диспетчера; точный artifact id уточнить при добавлении, версии — из BOM Spring Boot, без явных версий). Проверка: `mvn -pl txbox-consumer/txbox-consumer-api dependency:tree` показывает обе зависимости; `mvn -pl txbox-consumer/txbox-consumer-api -am install` — успех
- [x] 1.2 `git mv` `InboxEventDispatcher.java` → `txbox-consumer-api/.../io/txbox/consumer/dispatcher/`, пакет `io.txbox.consumer.dispatcher`; поправить его импорты (`InboxConfiguration` → `io.txbox.consumer.configuration`, `ProcessingOutcomeClassifier` → `io.txbox.consumer.util`). Проверка: файл компилируется после 1.3–1.4
- [x] 1.3 `git mv` `ProcessingOutcomeClassifier.java` → `txbox-consumer-api/.../io/txbox/consumer/util/`, пакет `io.txbox.consumer.util`; поправить javadoc-ссылку на диспетчер. Проверка: компилируется
- [x] 1.4 Создать нейтральный `io.txbox.consumer.configuration.InboxConfiguration` в api (только `domainEventBasePackages()`); старый `InboxConfiguration.java` в kafka-модуле удалить. Проверка: в api-модуле три новых класса, в kafka-модуле старого интерфейса нет
- [x] 1.5 Создать `KafkaInboxConfiguration extends InboxConfiguration` с методом `kafka()` в `io.txbox.consumer.kafka.configuration` (kafka-модуль). Проверка: компилируется
- [x] 1.6 `git mv` `InboxEventDispatcherTest.java` → `txbox-consumer-api` (пакет `io.txbox.consumer.dispatcher`); удалить из анонимной реализации `InboxConfiguration` override `kafka()` и импорт `InboxKafkaConfiguration`. Проверка: `mvn -pl txbox-consumer/txbox-consumer-api -am test` — зелёный
- [x] 1.7 Обновить импорты диспетчера (`io.txbox.consumer.kafka.dispatcher` → `io.txbox.consumer.dispatcher`) в `InboxKafkaListener`, `InboxKafkaListenerTest`, `RetryableLossTest` (kafka-модуль). Проверка: `mvn -pl txbox-consumer/txbox-consumer-kafka -am test` — зелёный, модуль компилируется без старых пакетов

## 2. Правка потребителей и разрыв зависимости rabbitmq → kafka (D2, D5)

- [x] 2.1 `InboxProperties` (consumer-starter): `implements InboxConfiguration` → `implements KafkaInboxConfiguration`, импорты обновить. Проверка: компилируется
- [x] 2.2 `InboxKafkaListenerRegistrar`: тип поля/параметра → `KafkaInboxConfiguration`, импорты обновить. Проверка: компилируется
- [x] 2.3 `InboxAutoConfiguration` (consumer-starter): импорты `InboxConfiguration`/`InboxEventDispatcher` → новые пакеты; тип параметра `inboxConfiguration` бина `inboxKafkaListenerRegistrar` (строка ~98) изменить с `InboxConfiguration` на `KafkaInboxConfiguration` — он передаётся в конструктор регистрара после 2.2. Проверка: `mvn -pl txbox-consumer/txbox-consumer-starter -am -DskipTests install` — успех
- [x] 2.4 `txbox-consumer-rabbitmq/pom.xml`: зависимость `txbox-consumer-kafka` заменить на `txbox-consumer-api`; обновить `<description>` (убрать «dispatcher reused from txbox-consumer-kafka»). Проверка: `mvn -pl txbox-consumer/txbox-consumer-rabbitmq dependency:tree` — нет `txbox-consumer-kafka` в compile-scope
- [x] 2.5 `InboxRabbitListener` и `InboxRabbitListenerTest`: импорт диспетчера → `io.txbox.consumer.dispatcher.InboxEventDispatcher`. Проверка: `mvn -pl txbox-consumer/txbox-consumer-rabbitmq -am test` — зелёный
- [x] 2.6 `RabbitMqInboxAutoConfiguration`: импорты → новые пакеты; из анонимного адаптера удалить override `kafka()` с `UnsupportedOperationException` и импорт `InboxKafkaConfiguration`; javadoc адаптера поправить (больше нет Kafka-секции). Проверка: `mvn -pl txbox-consumer/txbox-consumer-rabbitmq-starter -am -DskipTests install` — успех
- [x] 2.7 Прогнать Kafka IT: `mvn -pl txbox-consumer/txbox-consumer-starter -am test` (Docker) — `InboxMigrationTest`, `IntegrationRetryableTest` зелёные

## 3. Перенос changelog в txbox-consumer-jpa (D3, D4)

- [x] 3.1 `git mv` каталог `txbox-consumer-starter/src/main/resources/db/changelog/consumer/` → `txbox-consumer-jpa/src/main/resources/db/changelog/consumer/` (три файла, имена и внутренние include не менять). Проверка: файлы на новом месте, classpath-путь `db/changelog/consumer/...` сохранён
- [x] 3.2 `txbox-consumer-rabbitmq-starter/pom.xml`: удалить test-scope зависимость `txbox-consumer-starter`. Проверка: `mvn -pl txbox-consumer/txbox-consumer-rabbitmq-starter dependency:tree` — нет `txbox-consumer-starter`
- [x] 3.3 `RabbitMqIntegrationTest`: удалить `spring.autoconfigure.exclude` Kafka-автоконфигов (2 строки + комментарий). Проверка: `mvn -pl txbox-consumer/txbox-consumer-rabbitmq-starter -am test` (Docker) — `RabbitMqIntegrationTest` зелёный, changelog резолвится из consumer-jpa
- [x] 3.4 Прогнать `mvn -pl txbox-consumer/txbox-consumer-starter -am test` (Docker): `InboxMigrationTest` и `IntegrationRetryableTest` зелёные — changelog из consumer-jpa резолвится по прежнему пути, повторного применения changeset'ов нет

## 4. Документация

- [x] 4.1 README.md: карта модулей — `txbox-consumer-kafka` теперь только `InboxKafkaListener`; диспетчер/классификатор/`InboxConfiguration` — в `txbox-consumer-api`; changelog inbox — в `txbox-consumer-jpa`. Проверка: упоминаний старых пакетов/расположения changelog в README нет (`grep`)
- [x] 4.2 AGENTS.md: карта модулей (раздел 2) приведена в соответствие; убраны оговорки про зависимость rabbitmq→kafka и расположение changelog, если зафиксированы. Проверка: `grep` по AGENTS.md не находит устаревших формулировок
- [x] 4.3 Javadoc-ссылки на старые FQN: `OrderStateException` (coffeeshop) упоминает `ProcessingOutcomeClassifier в txbox-consumer-kafka` — поправить модуль в комментарии. Проверка: `grep -r "consumer.kafka.dispatcher\|consumer.kafka.util" --include=*.java` пуст

## 5. Финальный гейт

- [x] 5.1 `mvn clean install` всего реактора с тестами (Docker запущен): все 105 тестов зелёные, регрессий нет

## Workflow follow-up

- Архивировать change после прохождения ревью и полного прогона (отдельный workflow).
