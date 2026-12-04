# Proposal

## Why

Текущий пример кофейни показывает только мгновенный happy path: бариста автоматически публикует успех, ошибку приготовления невозможно воспроизвести через внешний интерфейс, а ожидание ответов сервисов ничем не ограничено. Нужно довести существующую хореографию до демонстрации persisted-таймаутов, ручных действий и корректных компенсаций при поздних событиях и добавить воспроизводимую установку всего демо в OrbStack Kubernetes без оркестратора или production-инфраструктуры.

## What Changes

- Добавить в order-service два сохраняемых в PostgreSQL deadline: ожидание `inventory.reserved`/`inventory.rejected` после оформления и ожидание `barista.drink-prepared`/`barista.drink-failed` после подтверждения резерва. Периодический обработчик на Spring Scheduling терминально отменяет просроченный заказ с `CancellationReason.TIMEOUT` и атомарно публикует `order.cancelled`.
- Сделать `READY` терминальным успешным состоянием. **BREAKING для доменного контракта примера:** удалить неиспользуемые выдачу/`COMPLETED`/`order.completed`, запретить `READY → CANCELLED`; гость может отменять заказ в `PLACED`, `CONFIRMED` и `PREPARING`, то есть вплоть до обработки `barista.drink-prepared`. После prepared отмена запрещена, а клиентская и системная отмены используют одну безопасную компенсацию.
- Заменить мгновенное автоматическое приготовление на тикеты с ручными действиями бариста: начать, успешно завершить, завершить ошибкой. Добавить transport-neutral событие `barista.drink-started`, чтобы order-service видел начало приготовления; существующие `barista.drink-prepared` и `barista.drink-failed` сохраняются.
- Завершить семантику складских резервов: `barista.drink-prepared` списывает активный резерв (`RESERVED → CONSUMED`), а `order.cancelled` освобождает только ещё активный резерв (`RESERVED → RELEASED`). Повторные и поздние события не выполняют вторую компенсацию.
- Явно обработать произвольный порядок доставки: терминальный заказ не изменяется поздними ответами; локальные решения склада `REJECTED/CANCELLED` и cancelled-тикеты бариста не позволяют поздним или повторным `order.placed`/`inventory.reserved` создать некомпенсированный резерв или новый тикет. Гонки изменений сериализуются блокировками соответствующих строк БД и поддерживаемой последовательной обработкой inbox, без обещания глобального порядка между producer'ами.
- Развить уже существующий Vaadin skeleton в одно приложение без авторизации с разделами «Клиент», «Бариста» и «Склад», сохранив `MainLayout`, `RootView`, `TxboxCoffeeshopAppShellConfigurator`, `UiServiceApplication` и существующий UI test. UI обращается к REST API трёх сервисов через HTTP Service Clients, обновляется при навигации/по кнопке и не участвует в хореографии.
- Расширить REST API примера только необходимыми операциями: чтение меню, действия с тикетами, просмотр резервов, пополнение и корректировка `onHand` с сохранением инвариантов остатков. Ручных reserve/release/consume endpoints не добавлять.
- Обновить Liquibase-changelog, docker-compose/Dockerfile, README и конфигурацию таймаутов. Зафиксировать подробный чек-лист ручной приёмки happy path, отказов, отмен, обоих timeout, рестарта, поздних событий и отсутствия двойной компенсации.
- Добавить самодостаточный Kubernetes deployment для OrbStack: четыре OCI images через `spring-boot:build-image`, JKube `k8s:resource`/`k8s:helm`, один Kafka KRaft и один PostgreSQL StatefulSet/PVC с тремя независимыми базами. Собрать приложения и инфраструктуру в единый `coffeeshop-<version>.tgz`; Vaadin доступен через NodePort без registry и Ingress.
- Новые unit/integration/browser/Kubernetes/E2E-тесты не создавать. Существующие тесты доменного модуля обновить только в местах, где изменившийся контракт событий и статусов делает текущие assertions устаревшими; chart проверяется явными lint/template-командами и ручной приёмкой.

## Capabilities

### New Capabilities

- `coffeeshop-saga-choreography`: жизненный цикл заказа и тикета, persisted-deadlines, ручное приготовление, резервирование/списание/освобождение ингредиентов, компенсации и правила поздних событий для Kafka-примера кофейни.
- `coffeeshop-demo-ui`: единое Vaadin-приложение с пользовательскими сценариями клиента, бариста и склада, REST-взаимодействием и ручным обновлением данных.
- `coffeeshop-kubernetes-deployment`: воспроизводимая сборка и установка всего демо одним Helm chart в OrbStack Kubernetes, локальные OCI images, единый PostgreSQL с тремя БД, Kafka и ручная проверка persistence/restart.

### Modified Capabilities

Нет: поведение и контракты общих TxBox capabilities не изменяются.

## Impact

- Затрагиваются только `txbox-examples/txbox-coffeeshop-example`: domain events/statuses, order/inventory/barista services, их JPA-сущности, repositories, Liquibase и REST controllers, существующий UI aggregator `txbox-coffeeshop-ui` с runnable `txbox-coffeeshop-admin-ui-service`, JKube/Helm-источники и Docker/Kubernetes/README. UI aggregator включается в example parent, а прямая root module запись удаляется без затрагивания unrelated edits, чтобы не было duplicate reactor modules.
- Используются существующие `txbox-producer-kafka-starter`, `txbox-consumer-kafka-starter`, `OutboxTemplate`, inbox dispatcher/handlers/storage. Kafka остаётся единственным транспортом этого примера; Saga-код зависит только от transport-neutral API.
- Добавляются Vaadin `25.3.7`, `vaadin-maven-plugin`, JKube `kubernetes-maven-plugin` `1.20.0` и pinned Paketo builder/run images с Java 25. Для deadlines используется Spring Scheduling, отдельный scheduler-фреймворк не нужен.
- В order БД добавляются два nullable timestamp, сохраняемый код причины и индексы для поиска просроченных заказов; в inventory БД — локальные решения `REJECTED/CANCELLED`, записываемые атомарно с соответствующим исходом для защиты от позднего `order.placed`. Центральное хранилище состояния саги не создаётся.
- docker-compose получает четвёртый процесс — Vaadin UI на порту `8083`; его три отдельные PostgreSQL сохраняются. Kubernetes-вариант использует ровно один PostgreSQL instance/PVC с базами `coffeeshop_order`, `coffeeshop_inventory`, `coffeeshop_barista` и раздельными JDBC URL.
- Итоговый установочный артефакт — `target/helm/coffeeshop-0.0.1-SNAPSHOT.tgz`, содержащий четыре application subcharts и infrastructure templates. Source chart/values/fragments находятся в репозитории; generated target charts, dependency archives и packaged chart не коммитятся.

## Out of Scope

- Saga Engine, оркестратор, Saga DSL, общая state machine framework, центральная saga-таблица и изменения модулей фреймворка TxBox.
- RabbitMQ-вариант кофейни, микс транспортов, второй набор проверок и транспортные зависимости в Saga/UI-коде.
- Авторизация, пользователи/роли, realtime-push/WebSocket, polling UI, технические разделы outbox/inbox, логи, метрики и JSON-редактор.
- Оплата, выдача, `COMPLETED`, автоматическое приготовление, искусственные задержки и `sleep`.
- Ручные кнопки/API reserve/release/consume, восстановление ингредиентов после успешного приготовления.
- `k8s:build`, `k8s:push`, локальный/удалённый registry, Ingress/TLS, альтернативные cluster profiles, operators, CI/CD и второй способ Kubernetes deployment.
- HA, бэкапы, NetworkPolicy, PDB, autoscaling, external secrets, monitoring, managed DB/Kafka, production hardening и параметризация для других clusters сверх необходимых demo values.
- Новые автоматизированные тесты и полноценная автоматическая проверка сценариев; ручную приёмку пользователь выполнит отдельно. Не заявляется PASS предыдущего `split-core-and-kafka-starters`, саги или Kubernetes install.
