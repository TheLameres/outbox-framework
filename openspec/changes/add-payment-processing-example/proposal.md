# Proposal

## Why

В репозитории есть однопроцессный `txbox-full-example` и распределённая сага `txbox-coffeeshop-example`, но нет примера, где надёжная доставка событий связана с финансовыми инвариантами. Нужен отдельный пример проведения внешнего платежа: идемпотентное создание, конкурентное резервирование средств, обработка статусов, двойная запись и сверка с внешней выпиской. Он должен демонстрировать возможности TxBox, а не переписывать существующие примеры или менять ядро фреймворка.

## What Changes

- Добавить Maven-модуль `txbox-examples/txbox-payment-example` с общим модулем событий `txbox-payment-domain` и двумя runnable-приложениями: `txbox-payment-service` и `txbox-payment-provider-simulator`.
- Реализовать создание платежа по `Idempotency-Key` с уникальным ограничением `(client_id, idempotency_key)` и контролем хеша исходного запроса.
- Атомарно резервировать RUB-средства через условное обновление `posted_balance - reserved_balance >= amount`; сохранять платёж, историю статуса и outbox-событие в одной локальной транзакции.
- Реализовать статусную машину `CREATED → RESERVED → PROCESSING → COMPLETED/REJECTED`, включая сокращение промежуточного перехода при финальном событии до `provider.payment-accepted`.
- Через Kafka и TxBox отправлять `payment.execution-requested` в provider-simulator. Провайдер сохраняет операцию по бизнес-ключу `paymentId`, публикует принятие и позволяет вручную завершить её успехом или отказом.
- На успех списывать резерв ровно один раз, создавать сбалансированную ledger-транзакцию и переводить платёж в `COMPLETED`; на окончательный отказ освобождать только активный резерв.
- Сделать повторные и поздние события бизнес-идемпотентными. Inbox-дедупликация по `messageId` дополняется блокировкой платежа, проверкой текущего состояния и уникальностью ledger-транзакции по `paymentId`.
- Добавить сверку внутренних платежей с REST-выпиской provider-simulator: `MATCHED`, `MISSING_INTERNAL`, `MISSING_EXTERNAL`, `AMOUNT_MISMATCH`, `STATUS_MISMATCH`, `DUPLICATE`.
- Автоматически восстанавливать только однозначные активные платежи по совпавшим идентификатору, сумме и валюте. Отсутствие платежа в выписке не должно автоматически отклонять его или снимать резерв.
- Добавить REST API, Liquibase, Testcontainers-тесты, Docker Compose с Kafka/PostgreSQL и русскоязычную документацию с командами воспроизведения happy path, отказов, повторов и сверки.

## Capabilities

### New Capabilities

- `payment-processing-example`: наблюдаемый жизненный цикл внешнего платежа, финансовые инварианты, события provider-simulator и сверка в рамках нового демонстрационного модуля.

### Modified Capabilities

Нет. Контракты и поведение TxBox core/producer/consumer и существующих примеров не изменяются.

## Impact

- В `txbox-examples/pom.xml` добавляется `txbox-payment-example`; корневой реактор получает новый пример только через существующий `txbox-examples` aggregator.
- Используются Java 25, Spring Boot 4.1.2, `txbox-producer-kafka-starter`, `txbox-consumer-kafka-starter`, PostgreSQL 17, Liquibase и Jackson 3.x.
- Каждое приложение получает собственную PostgreSQL-базу. Kafka использует общий топик `payment.events`; ключ всех записей одного платежа — `paymentId`.
- Изменения ограничиваются новым example-модулем, регистрацией в `txbox-examples/pom.xml` и документацией `README.md`/`AGENTS.md` с картой нового примера. Модули фреймворка не редактируются.
- Демо-порты: payment-service `8084`, provider-simulator `8085`. Compose поднимает один PostgreSQL с двумя базами и один Kafka KRaft.

## Out of Scope

- Реальные платёжные системы, банковские API, карточная авторизация, clearing/settlement реальных сетей и PCI DSS.
- Производственный план счетов, мультивалютность, конвертация, комиссии, овердрафт, частичное исполнение, возвраты и chargeback.
- HTTP callbacks, подписи провайдера, OAuth, mTLS, шифрование и секреты production-уровня.
- UI, Kubernetes/Helm, RabbitMQ-вариант, микс транспортов и высокая доступность.
- Saga Engine, оркестратор, event sourcing, распределённые транзакции и изменения `OutboxPoller`/inbox listener.
- Гарантия exactly-once между PostgreSQL, Kafka и внешним провайдером; пример демонстрирует at-least-once плюс идемпотентную бизнес-обработку.
