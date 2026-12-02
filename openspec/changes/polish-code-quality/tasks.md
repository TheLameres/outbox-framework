# Tasks

## 1. Локальные исправления контрактов и ресурсов

- [ ] 1.1 M1/L2: заменить deprecated Confirm.isAck/getReason на supported API в RabbitMqOutboxPublisher, удалить устаревший shortcut и неиспользуемый @Slf4j; проверка — RabbitMqOutboxPublisherTest проходит для ack/nack/returned/timeout, idea_get_file_problems больше не показывает MarkedForRemoval и UnusedLoggerLombok для файла.
- [ ] 1.2 M1: заменить deprecated ListenerExecutionFailedException в RabbitMqInboxAutoConfigurationTest на актуальный API без смены смысла retry/fatal-сценариев; проверка — RabbitMqInboxAutoConfigurationTest проходит без Docker, MarkedForRemoval для файла отсутствует.
- [ ] 1.3 M1: заменить deprecated DeadlockLoserDataAccessException в ProcessingOutcomeClassifier на supported Spring DAO-тип и добавить точечный тест deadlock → Retryable; проверка — новый тест и InboxEventDispatcherTest проходят, классификация DataIntegrityViolation/IllegalArgument/IllegalState не изменилась.
- [ ] 1.4 H3/L2: перенести resolve/conversion/send внутри классификации исходов KafkaOutboxPublisher и удалить неиспользуемый @Slf4j; добавить unit-тест resolver failure → Fatal и сохранить текущие broker timeout/Retryable-правила; проверка — тесты KafkaOutboxPublisher проходят, publish не бросает проверенные runtime-сценарии, а conversion находится внутри try по коду.
- [ ] 1.5 H3: аналогично закрыть resolve/conversion/send RabbitMqOutboxPublisher исходами публикации и добавить resolver failure → Fatal; проверка — RabbitMqOutboxPublisherTest покрывает новый случай и все прежние ack/nack/conversion/broker-сценарии, сигнатура API не изменилась.
 - [ ] 1.6 M2: реализовать AutoCloseable в OutboxPoller, закрывать executor и восстанавливать interrupt при Future.get()/semaphore.acquire(); сохранить тесты close, повторного close и прерывания и добавить coordinated unit-тест на latches: publisher заблокирован, close() запущен параллельно и не завершается до release, после release активная публикация завершается и только затем executor закрывается; проверка — все перечисленные unit-тесты проходят для virtualThreads=true/false там, где применимо, преждевременного close нет, а claim → publish вне TX → applyOutcomes и аннотации store не изменены.
- [ ] 1.7 M4: добавить warning с cause в InboxMetrics.publishMetrics без retry и без проброса ошибки; проверка — unit-тест с OutputCaptureExtension подтверждает сообщение/cause и нормальное завершение publishMetrics при падающем InboxStore, новых зависимостей нет.

## 2. Согласование примеров и документации

- [ ] 2.1 M3: задать в full-example явные eventType со строковыми значениями OrderCreated и OrderChangeStatus; проверка — строки совпадают с двумя @InboxEventHandler в OrderListener, DomainEventScannerTest и компиляция full-example проходят, wire-имена не изменились.
- [ ] 2.2 M3: обновить примеры/Javadoc в DomainEvent, DomainEventScanner, OutboxTemplate и InboxEventDispatcher так, чтобы явный eventType был нормой, а simple-name fallback описывался только как поддерживаемое legacy-поведение; проверка — code examples компилируемы по смыслу, fallback-код и его fixtures не удалены, изменений .java за пределами комментариев в этих четырёх файлах нет.
- [ ] 2.3 L1: исправить ProcessingOutcome, InboxEventHandler и InboundEventContext: описать Kafka и RabbitMQ-семантику, убрать ссылку на несуществующий fromThrowable и обещание отсутствующих partition/offset; проверка — документация совпадает с InboxKafkaListener/InboxRabbitListener, транзакционный код и инварианты не затронуты.
- [ ] 2.4 L1/L2: удалить из OutboxMetrics заявление о несуществующих counters и неиспользуемый @Slf4j, удалить speculative SchemaRegistry-TODO из DomainEventScanner.scan(); проверка — оставшиеся Javadoc соответствуют зарегистрированным gauges, scan() содержит только исполняемую логику и актуальные комментарии, core/starter компилируются.

## 3. Быстрые безопасные чистки

- [ ] 3.1 L2: удалить подтверждённые unused imports в восьми перечисленных в design файлах full-example и coffeeshop (OrderEvents, applications, listeners, AbstractEntity, MenuItemEntity), не запуская общий reformat; проверка — повторный idea_lint_files для этих файлов не содержит Unused import, остальные предупреждения не скрыты suppressions.
- [ ] 3.2 L3: удалить IngredientRepository, IngredientEntity.of/toDomain, MenuItemEntity.toDomain и MenuItemRepository.findAllByOrderByCodeAsc после повторного usage-поиска; проверка — вызовов не появилось, Liquibase и сами JPA-сущности остались, test-compile coffeeshop-модулей проходит, лишние imports удалены.
 - [ ] 3.3 L5: переименовать OrderTest.cannotReserveMoreThanAvailableInStatusGraph по смыслу READY-перехода и удалить unused ready; обновить RetryableLossTest и IntegrationRetryableTest.java:40-50 как regression-сценарии прежнего дефекта, указав, что текущий InboxKafkaListener.java:159-166 бросает исключение при Retryable; проверка — OrderTest и RetryableLossTest проходят, IntegrationRetryableTest проходит test-compile без Docker, его assertions/annotations и поведение не изменены, stale-утверждения о возврате без исключения удалены.
- [ ] 3.4 L5: заменить Optional.get()-chains в RabbitConvertersTest на выразительные AssertJ Optional assertions; проверка — RabbitConvertersTest проходит с теми же проверяемыми значениями, OptionalGetWithoutIsPresent и Convert2MethodRef для этих мест устранены без suppressions.
- [ ] 3.5 L5: хранить AnnotationConfigApplicationContext полем InboxEventDispatcherTest и закрывать его в @AfterEach; проверка — все dispatcher-тесты проходят, close вызывается даже после failed-теста по структуре JUnit lifecycle, поведение dispatcher не менялось.
 - [ ] 3.6 L4: закрепить существующие совместимые PostgreSQL 17.x и Apache Kafka-теги в четырёх Testcontainers-конфигурациях и обновить только latest-Javadoc IntegrationRetryableTest.java:54-55 после regression-описания из задачи 3.3; проверка — существование/совместимость тегов подтверждена, grep не находит postgres:latest или apache/kafka:latest в src, test-compile затронутых модулей проходит; полный Docker-прогон и изменение поведения теста не требуются.

## 4. H1: единый Kafka converter с сохранением listener-семантики

- [ ] 4.1 Добавить InboxMessageKafkaConverterTest для valid/missing/malformed messageId, occurredAt fallback, source/sourceId и record timestamp как receivedAt; перенести текущую lenient-семантику listener в InboxMessageKafkaConverter.convert; проверка — новые тесты фиксируют именно baseline из design H1 и проходят, сигнатура convert не изменилась.
- [ ] 4.2 Заменить ручную сборку сообщения в InboxKafkaListener на InboxMessageKafkaConverter.convert, удалить parseUUID/parseInstant и unused KafkaListener import, собирать InboundEventContext из готового message; проверка — InboxKafkaListenerTest, RetryableLossTest и новый converter-test проходят, usage-поиск показывает один production-путь ConsumerRecord → InboxMessage, dedup/ack/TX-инварианты не изменены.

## 5. H2: отделение producer-стартера от JPA-реализации

 - [ ] 5.1 Сделать OutboxStore extends MessageStore<OutboxMessage> и использовать OutboxStore в полях OutboxHealthIndicator, OutboxMetrics, OutboxMaintenance и параметрах OutboxAutoConfiguration; добавить новые OutboxStore-конструкторы, сохранив прежние public JpaOutboxStore-конструкторы делегирующими overloads (в health/maintenance заменить @RequiredArgsConstructor на явные конструкторы); проверка — reactor test-compile проходит, reflection-тест или javap подтверждает оба JVM-дескриптора у каждого из трёх классов и исключает NoSuchMethodError для старых вызовов, JpaOutboxStore реализует унаследованные методы, в описании коммита явно указан остающийся BREAKING source-риск для внешних реализаций.
- [ ] 5.2 Добавить @ConditionalOnMissingBean(OutboxStore.class) на default JPA store-бин и context-тест с пользовательским OutboxStore; проверка — тест подтверждает один выбранный custom store и его использование template/health/metrics/maintenance без JPA-бина, default-конфигурация по-прежнему создаёт JpaOutboxStore.

## 6. Итоговая проверка change

- [ ] 6.1 Выполнить mvn clean install -DskipTests для всего реактора и все названные выше unit/context-тесты без Docker-интеграционных классов; проверка — 21 модуль и test sources компилируются, каждый изменённый сценарий зелёный, любой незапущенный Docker suite явно перечислен в итоговой заметке.
 - [ ] 6.2 Повторно прогнать idea_lint_files по всем изменённым Java-файлам и просмотреть итоговый diff на соответствие H1–L5 и AGENTS.md; проверка — перечисленные MarkedForRemoval/Deprecation/unused-паттерны устранены, новых errors нет, environment-only JPA/Spring warnings не глушились, нет изменений схемы, wire-имён, зависимостей и транзакционных инвариантов; reflection/javap-проверка подтверждает прежние JVM-дескрипторы JpaOutboxStore-конструкторов и новые OutboxStore-overloads, поэтому риск NoSuchMethodError закрыт, а H2 остаётся единственным явным source-breaking пунктом.

## Критерии приёмки плана и применения

- Аудит покрывает все 21 модулей и 161 Java-файл production/test/examples; generated, vendor и target исключены.
- Все 12 находок H1–H3, M1–M4, L1–L5 имеют место, доказательство, влияние, рекомендацию в design.md и хотя бы одну проверяемую задачу выше.
- Ни одна рекомендация не основана только на теоретическом баге или environment-only IDE warning; каждая задача содержит собственную проверку.
 - Быстрые правки отделены от H1/H2; H2 — единственный запланированный source-breaking контрактный риск и явно помечен. Binary-риск смены трёх конструкторов закрыт сохранением старых JVM-дескрипторов через делегирующие overloads. Wire-формат, публичные конфигурационные ключи и инварианты сохраняются.
- Реализация сейчас не выполняется; полный Docker-интеграционный прогон, общий redesign, новые зависимости/абстракции и косметический reformat не входят в change.
