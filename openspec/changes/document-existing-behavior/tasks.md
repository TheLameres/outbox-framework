# Tasks

## 1. Спецификации

- [x] 1.1 Спека `event-model`: модель сообщений, `@DomainEvent`, заголовки `txbox-*`, контракты PublishOutcome/ProcessingOutcome, API обработчиков. Готово: файл `specs/event-model/spec.md` в change, требования соответствуют коду txbox-core, producer-api, consumer-api.
- [x] 1.2 Спека `outbox-publishing`: три транзакции поллера, параллельная публикация, применение исходов, OutboxTemplate, планировщик и обслуживание. Готово: `specs/outbox-publishing/spec.md`, поведение сверено с OutboxPoller, JpaOutboxStore, OutboxSchedulerManager, OutboxMaintenance.
- [x] 1.3 Спека `outbox-storage`: таблица и changelog outbox, сущность/репозиторий, общие JPA-абстракции, регистрация пакетов сущностей. Готово: `specs/outbox-storage/spec.md`, сверено с txbox-producer-jpa, txbox-jpa, changelog producer.
- [x] 1.4 Спека `kafka-transport`: продюсер (ключ партиции, классификация ошибок), консьюмер (транзакция, дедупликация, fallback messageId, ack-политика, ограничение DLQ). Готово: `specs/kafka-transport/spec.md`, сверено с KafkaOutboxPublisher, конвертерами txbox-kafka, InboxKafkaListener.
- [x] 1.5 Спека `starter-autoconfiguration`: автоконфигурации Kafka-стартеров, properties `txbox.producer` / `txbox.consumer`, программная регистрация listener'а. Готово: `specs/starter-autoconfiguration/spec.md`, сверено с OutboxAutoConfiguration, InboxAutoConfiguration, properties, imports-файлами.

## 2. Проверка

- [ ] 2.1 Выполнить `openspec validate document-existing-behavior` и устранить замечания. Готово: валидация проходит без ошибок.
- [ ] 2.2 Проверить отсутствие дублирования требований с существующими спеками (`message-position`, `rabbitmq-outbox`, `rabbitmq-inbox`, `inbox-event-dispatching`, `consumer-packaging`). Готово: новые спеки только ссылаются на их границы.

## 3. Сопровождение (вне apply, для оркестратора/пользователя)

- [ ] 3.1 Передать пользователю зафиксированные в design.md расхождения код↔AGENTS.md (eventType fallback, javadoc про DLQ, javadoc про RECEIVED при Retryable) — кандидаты на отдельные change.
