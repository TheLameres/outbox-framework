# Design

## Context

См. proposal.md → Why. Текущее состояние:

- `txbox-consumer-kafka` содержит транспорт-нейтральные `InboxEventDispatcher` (`io.txbox.consumer.kafka.dispatcher`), `ProcessingOutcomeClassifier` (`io.txbox.consumer.kafka.util`) и интерфейс `InboxConfiguration` (`io.txbox.consumer.kafka.configuration`), который смешивает нейтральный `domainEventBasePackages()` и Kafka-специфичный `kafka() → InboxKafkaConfiguration`.
- Потребители `InboxConfiguration`: `InboxProperties` (consumer-starter, implements), анонимный адаптер в `RabbitMqInboxAutoConfiguration` (бросает `UnsupportedOperationException` на `kafka()`), `InboxKafkaListenerRegistrar` (читает `kafka()`), анонимная реализация в `InboxEventDispatcherTest`.
- `txbox-consumer-rabbitmq` зависит от `txbox-consumer-kafka` только ради диспетчера: все его импорты после переноса закрываются модулями `txbox-consumer-api` и `txbox-rabbitmq`.
- Changelog `db/changelog/consumer/{01-create-txbox-inbox-messages.xml, 02-transport-neutral-position.xml, v1-cumulative-changelog.xml}` лежит в `txbox-consumer-starter/src/main/resources`. Все ссылки на него — по classpath-пути `db/changelog/consumer/...`: мастер-changelog'и examples (`txbox-full-example`, coffeeshop order/inventory/barista), тестовый `rabbitmq-it-changelog.xml`, тесты `InboxMigrationTest` и `IntegrationRetryableTest`.
- `txbox-consumer-rabbitmq-starter` имеет test-scope зависимость на `txbox-consumer-starter` + `spring.autoconfigure.exclude` Kafka-автоконфигов в `RabbitMqIntegrationTest` — оба добавлены ради changelog.
- `txbox-consumer-api` уже содержит контракты (`InboxStore`, аннотации, модели) в пакетах `io.txbox.consumer.{store,annotation,model,outcome}` и зависит от `txbox-core` + `spring-boot-starter` (включает spring-boot-autoconfigure, нужный диспетчеру для `AutoConfigurationPackages`). Корневой pom даёт всем модулям lombok и `spring-boot-starter-test`.
- Текущих зависимостей api **недостаточно** для переезжающих классов: `InboxEventDispatcher` импортирует `tools.jackson.databind.ObjectMapper` (Jackson 3, отдельный артефакт), `ProcessingOutcomeClassifier` — `org.springframework.dao.*` (живёт в `spring-tx`); транзитивно они приходят через `txbox-kafka`/`txbox-consumer-jpa`, которых у api нет. В pom api добавляются `spring-tx` и Jackson 3 databind (версии из BOM Spring Boot) — см. D1.

## Goals / Non-Goals

**Goals:**

- `txbox-consumer-rabbitmq` собирается без `txbox-consumer-kafka`.
- RabbitMQ-only сервис получает inbox-миграцию из `txbox-consumer-jpa`.
- Ноль изменений в `DATABASECHANGELOG` существующих БД.
- Минимальный дифф: перемещение файлов + правка импортов/объявлений, без попутных рефакторингов.

**Non-Goals:**

- Переименование модулей/артефактов и поведение диспетчера/слушателей (см. proposal → Вне скоупа).
- Введение нового модуля под нейтральный код (решение пользователя — путь «а», всё в `txbox-consumer-api`).

## Decisions

### D1. Пакеты переносимых классов: `io.txbox.consumer.<concept>`, без сегмента `.api.`

Бриф допускал схему `io.txbox.consumer.api.*`. Выбираем схему, уже принятую в модуле `txbox-consumer-api`: существующие классы лежат в `io.txbox.consumer.{store,annotation,model,outcome}` без `.api.` — вводить вторую конвенцию в том же модуле незачем.

- `io.txbox.consumer.kafka.dispatcher.InboxEventDispatcher` → `io.txbox.consumer.dispatcher.InboxEventDispatcher`
- `io.txbox.consumer.kafka.util.ProcessingOutcomeClassifier` → `io.txbox.consumer.util.ProcessingOutcomeClassifier`
- `io.txbox.consumer.kafka.configuration.InboxConfiguration` → `io.txbox.consumer.configuration.InboxConfiguration` (нейтральная часть, см. D2)

Классы переносятся `git mv` с правкой только `package`/импортов и javadoc-ссылок на старые FQN. Тест `InboxEventDispatcherTest` переезжает в `txbox-consumer-api` вслед за диспетчером (root pom уже даёт `spring-boot-starter-test`).

Вместе с классами в `txbox-consumer-api/pom.xml` добавляются compile-зависимости, которые они требуют и которых в api нет: `org.springframework:spring-tx` (`org.springframework.dao.*` в классификаторе) и Jackson 3 databind (`tools.jackson`, `ObjectMapper` в диспетчере); версии управляются BOM Spring Boot, точный артефактный id Jackson-кодер уточняет при добавлении. Зависимости добавляются до `git mv`, чтобы каждый шаг оставлял реактор компилируемым.

### D2. Расщепление `InboxConfiguration`: суб-интерфейс `KafkaInboxConfiguration` в kafka-модуле

Альтернативы:
- **(а) Параметризация** `InboxConfiguration<T>` — больше дифф, хуже читаемость, ничего не даёт: у диспетчера нет generic-потребности.
- **(б) Оставить `kafka()` с default-методом, бросающим исключение** — прячет Kafka в нейтральном контракте, сохраняет ловушку `UnsupportedOperationException`.
- **(в) Суб-интерфейс (выбрано).**

В api уходит нейтральный интерфейс:

```java
// io.txbox.consumer.configuration (txbox-consumer-api)
public interface InboxConfiguration {
    List<String> domainEventBasePackages();
}
```

В kafka-модуле — расширение рядом с `InboxKafkaConfiguration`:

```java
// io.txbox.consumer.kafka.configuration (txbox-consumer-kafka)
public interface KafkaInboxConfiguration extends InboxConfiguration {
    InboxKafkaConfiguration kafka();
}
```

Правки потребителей:
- `InboxProperties` (consumer-starter): `implements InboxConfiguration` → `implements KafkaInboxConfiguration` (record уже имеет оба компонента, тело не меняется).
- `InboxKafkaListenerRegistrar`: тип поля/параметра `InboxConfiguration` → `KafkaInboxConfiguration` (единственный читатель `kafka()`).
- `RabbitMqInboxAutoConfiguration#inboxConfiguration(...)`: адаптер реализует нейтральный `InboxConfiguration`, переопределение `kafka()` с `UnsupportedOperationException` удаляется, импорт `InboxKafkaConfiguration` удаляется.
- `InboxEventDispatcher`: зависит от нейтрального `InboxConfiguration`, использует только `domainEventBasePackages()` — как и сейчас.
- `InboxEventDispatcherTest`: анонимная реализация теряет override `kafka()`.

### D3. Changelog: перенос файлов с сохранением classpath-пути

Liquibase идентифицирует changeset по тройке `(id, author, filepath)`, где `filepath` — путь changelog-файла так, как его видит Liquibase (для include с `relativeToChangelogFile="true"` — путь относительно корня classpath). Файлы переносятся из `txbox-consumer-starter/src/main/resources/db/changelog/consumer/` в `txbox-consumer-jpa/src/main/resources/db/changelog/consumer/` **без переименования и без смены каталога внутри ресурсов**.

Следствия:
- `DATABASECHANGELOG` существующих БД валиден: filepath `db/changelog/consumer/01-....xml` не меняется → `logicalFilePath` не нужен, миграционных действий для пользователей нет.
- Все внешние ссылки (`db.changelog-master.xml` examples, `rabbitmq-it-changelog.xml`, `spring.liquibase.change-log` в тестах) продолжают резолвиться: `txbox-consumer-jpa` — compile-зависимость обоих стартеров, ресурс на classpath по тому же пути. Examples не трогаем.
- Дефолт `spring.liquibase.change-log` нигде в стартерах не задан (каждый сервис/exam­ple указывает путь сам) — менять нечего.

Альтернатива «новый путь + `logicalFilePath` в каждом changeset» отклонена: больше дифф, новый путь нужно документировать, а выигрыша нет — старый путь `db/changelog/consumer/` транспортно-нейтрален по имени.

### D4. Судьба test-scope зависимости rabbitmq-starter → consumer-starter: удалить

По pom и тестам зависимость нужна была только ради changelog-ресурса (комментарий в `RabbitMqIntegrationTest`: «changelog берём из его jar»); единственное другое использование — `spring.autoconfigure.exclude` Kafka-автоконфигов, которое само существует только потому, что зависимость тащит их на classpath. После D3 changelog резолвится из `txbox-consumer-jpa` (compile-зависимость), поэтому зависимость и обе строки exclude удаляются. Тестовые классы `RabbitMqIntegrationTest` импортов из `io.txbox.consumer.starter.*` не имеют (проверено grep'ом).

### D5. Зависимость `txbox-consumer-rabbitmq`: заменить kafka на api

В pom `txbox-consumer-rabbitmq` зависимость `txbox-consumer-kafka` заменяется на `txbox-consumer-api` (импорты модуля после переноса: `io.txbox.consumer.{dispatcher,model,outcome,store}` + `io.txbox.rabbitmq.*` + spring-amqp). `txbox-consumer-jpa` модулю не нужен — он работает через интерфейс `InboxStore`. Описание артефакта в pom («dispatcher reused from txbox-consumer-kafka») обновляется.

## Risks / Trade-offs

- [Конфликт двух jar'ов с одинаковым ресурсом `db/changelog/consumer/...`, если сервис подключает и старый consumer-starter старой версии, и новый consumer-jpa] → Внутри одной версии реактора дубля нет (файлы удаляются из consumer-starter тем же коммитом); смешение версий — стандартный риск любой библиотеки, не митигируется.
- [Внешние потребители библиотеки, импортировавшие старые FQN, сломаются при обновлении] → Осознанный BREAKING, зафиксирован в proposal; проект исследовательский, версия 0.0.1-SNAPSHOT.
- [Модуль `txbox-consumer-kafka` перестаёт компилироваться сразу после `git mv` диспетчера: `InboxKafkaListener` и тесты (`InboxKafkaListenerTest`, `RetryableLossTest`) импортируют старый FQN] → Импорты обновляются в том же этапе 1 (задача 1.7) с проверкой `mvn -pl txbox-consumer/txbox-consumer-kafka -am test`; реактор компилируем на каждом шаге.
- [В api-модуле не хватает зависимостей для переезжающих классов (`spring-tx`, Jackson 3 databind)] → Добавляются в pom api до переноса (D1, задача 1.1); тестовые зависимости даёт root pom (`spring-boot-starter-test` всем модулям). Проверяется модульным прогоном `mvn -pl txbox-consumer/txbox-consumer-api -am test`.
- [Регрессия в тестах, ссылающихся на старые пакеты/путь changelog] → Критерий готовности каждого этапа — модульный `mvn test`; финальный гейт — полный `mvn clean install` со всеми 105 тестами (Docker для IT).
