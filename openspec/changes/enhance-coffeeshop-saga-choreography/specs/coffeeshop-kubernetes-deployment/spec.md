# Spec Delta

## Purpose

Определяет воспроизводимую установку всего coffeeshop в OrbStack Kubernetes одним packaged Helm chart: четыре приложения, Kafka KRaft и один PostgreSQL с тремя независимыми базами, локальными images и проверяемым persistence без production-инфраструктуры.

## ADDED Requirements

### Requirement: Сборка создаёт единый установочный Helm-артефакт

Проект SHALL производить self-contained `coffeeshop-<version>.tgz`, включающий order, inventory, barista, Vaadin UI, Kafka и PostgreSQL. Source chart, values и resource fragments MUST храниться в репозитории; generated charts, dependency archives и packaged chart MUST NOT коммититься.

#### Scenario: Packaged chart готов к установке

- **WHEN** пользователь выполнил документированные build/package-команды для версии `0.0.1-SNAPSHOT`
- **THEN** создан `target/helm/coffeeshop-0.0.1-SNAPSHOT.tgz`, который можно передать `helm install` без предварительного обращения к исходным subcharts

#### Scenario: Статическая проверка chart

- **WHEN** пользователь выполняет `helm lint` и `helm template` для единого chart
- **THEN** обе команды завершаются без ошибок и rendered manifest содержит все приложения и инфраструктуру без создания нового test suite

### Requirement: Build pipeline разделяет images и Kubernetes resources

Pipeline SHALL выполняться в порядке `k8s:resource → spring-boot:build-image → k8s:helm → umbrella chart`. Каждый из четырёх Java modules MUST получить OCI image через Spring Boot Buildpacks; `k8s:build` и `k8s:push` MUST NOT вызываться.

#### Scenario: Четыре image без registry

- **WHEN** pipeline выполнен с OrbStack Docker daemon
- **THEN** локально существуют images для order, inventory, barista и UI с не-`latest` tags, а JKube создал descriptors/charts без сборки или push собственных images

#### Scenario: Umbrella собирает локальные subcharts

- **WHEN** четыре JKube application charts уже сгенерированы
- **THEN** umbrella разрешает их как локальные dependencies и добавляет собственные Kafka/PostgreSQL templates перед упаковкой единого `.tgz`

### Requirement: Локальные images работают в OrbStack Kubernetes

Application images SHALL иметь configurable names/tags и `imagePullPolicy: IfNotPresent`, чтобы OrbStack использовал локально собранные images без registry. Service URLs и NodePort MUST быть рассчитаны на OrbStack; обязательной поддержки другого cluster нет.

#### Scenario: Установка без pull из registry

- **WHEN** packaged chart установлен в OrbStack после локальной сборки images
- **THEN** четыре приложения запускаются без `ImagePullBackOff`, registry credentials и `k8s:push`

#### Scenario: Доступ к UI

- **WHEN** UI Service создан как NodePort с портом `30083`
- **THEN** Vaadin доступен на `http://localhost:30083`, а Ingress, TLS и port-forward не требуются

### Requirement: Один PostgreSQL хранит три независимые базы

Kubernetes deployment SHALL содержать ровно один PostgreSQL StatefulSet с одной репликой и одним PVC. Init-конфигурация MUST создавать `coffeeshop_order`, `coffeeshop_inventory`, `coffeeshop_barista`; каждый сервис MUST использовать свою базу через отдельный JDBC URL.

#### Scenario: Инициализация трёх баз

- **WHEN** PostgreSQL стартует на пустом PVC
- **THEN** создаются три базы, а Liquibase каждого приложения создаёт таблицы только в собственной базе без общих schemas/tables

#### Scenario: Пересоздание PostgreSQL pod

- **WHEN** pod PostgreSQL удалён и StatefulSet создаёт его повторно
- **THEN** новый pod монтирует прежний PVC, три базы и ранее созданные заказы/резервы/тикеты сохраняются

### Requirement: Kafka и зависимости запускаются без скрытого порядка Helm

Deployment SHALL содержать один Kafka KRaft с одной репликой и инициализацию общего топика. Старт приложений MUST быть устойчив к произвольному порядку создания ресурсов: ожидание готовности БД/топика и повторные запуски MUST приводить к работающему контуру без ручного упорядочивания Helm-объектов.

#### Scenario: Kafka создан позже приложений

- **WHEN** приложения запущены до готовности Kafka или создания `coffee.events`
- **THEN** init/startup-механизмы ждут топик, приложения не требуют повторного `helm install` после его появления

#### Scenario: PostgreSQL ещё не готов

- **WHEN** приложение запущено до readiness своей базы
- **THEN** оно ожидает нужную базу и становится Ready только после успешного подключения и миграций

### Requirement: Demo workloads имеют probes и ограниченные resources

Каждое приложение, Kafka и PostgreSQL SHALL иметь одну реплику, startup/readiness/liveness probes и requests/limits из values. Приложения получают service URLs, credentials и saga timeouts через конфигурацию chart.

#### Scenario: Конфигурация через values

- **WHEN** пользователь меняет image names/tags, resource requests/limits, demo credentials или оба saga timeout в values
- **THEN** rendered manifests используют эти значения без правки application кода или generated target-файлов

#### Scenario: Внутренняя связность

- **WHEN** все pods стали Ready
- **THEN** три бизнес-сервиса используют внутренние Kafka/PostgreSQL Services, а UI — внутренние REST base URLs трёх сервисов

### Requirement: README описывает полный OrbStack lifecycle

Проект SHALL документировать prerequisites, Docker context, build/package/lint/template, install в отдельный namespace, ожидаемые pods/services/PVC, Vaadin-сценарии, restart с deadline, PostgreSQL persistence и uninstall. Автоматический Kubernetes/E2E PASS MUST NOT заявляться.

#### Scenario: Ручная приёмка deadline после перезапуска

- **WHEN** пользователь перезапускает application pod с активным persisted deadline и не завершает ожидаемую стадию
- **THEN** исходный deadline срабатывает после создания нового pod, выполняется одна компенсация и заказ остаётся терминальным

#### Scenario: Полный uninstall

- **WHEN** пользователь выполняет документированные `helm uninstall` и удаление demo namespace
- **THEN** release, workloads, Services, Job, ConfigMap/Secret и PVC демо удалены из этого namespace
