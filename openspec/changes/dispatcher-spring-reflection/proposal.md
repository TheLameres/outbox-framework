# Proposal

## Why

`InboxEventDispatcher` регистрирует handler-методы ручной рефлексией: хрупкий обход
`getSuperclass()` ради CGLIB-прокси, `method.getAnnotation()` без поддержки мета-аннотаций и
`@AliasFor`, прямой обход `getDeclaredMethods()` без учёта интерфейсов и bridge-методов, и
кастомное поле `order()` в `@InboxEventHandler` там, где Spring уже даёт идиоматичный `@Order`.
Из-за этого handler за JDK-прокси не регистрируется, generics-интерфейсы дают двойную регистрацию,
а составные аннотации не резолвятся. Перекладка на идиоматичные Spring-механизмы
(`ClassUtils`, `AnnotatedElementUtils`, `MethodIntrospector`, `SmartInitializingSingleton`,
`@Order`) устраняет эти хрупкие места и приводит фреймворк к ожидаемым для Spring-разработчика
конвенциям.

## What Changes

- **(а) Рефлексия → Spring-утилиты** в `InboxEventDispatcher` (txbox-consumer-kafka):
  - ручной `getSuperclass()` → `ClassUtils.getUserClass(bean)` (покрывает CGLIB, JDK-прокси,
    scoped proxies);
  - `method.getAnnotation(InboxEventHandler.class)` →
    `AnnotatedElementUtils.findMergedAnnotation(method, InboxEventHandler.class)`
    (мета-аннотации, `@AliasFor`);
  - обход `targetClass.getDeclaredMethods()` → `MethodIntrospector.selectMethods(...)`
    (интерфейсы, bridge-методы, most-specific method, без двойной регистрации).
- **(б) Лайфсайкл**: `InitializingBean.afterPropertiesSet()` →
  `SmartInitializingSingleton.afterSingletonsInstantiated()` — гарантия видимости всех
  listener-бинов, включая поздно созданные.
- **(в) Порядок handler'ов → Spring `@Order`**:
  - **BREAKING**: поле `order()` удаляется из `@InboxEventHandler` (txbox-consumer-api);
    порядок задаётся `@org.springframework.core.annotation.Order` на методе handler'а;
  - **BREAKING (поведение)**: отсутствие `@Order` → `Ordered.LOWEST_PRECEDENCE`
    (Spring-идиома «без аннотации — последним»); текущий дефолт `order = 0` означал «первым»;
  - сортировка — Spring-семантика чтения `@Order` с метода (аналог
    `AnnotationAwareOrderComparator`);
  - обновить все использования `order = ...` в тестах диспетчера и упоминания в README.md.
- Инвариант в AGENTS.md переписан: запрет `@Transactional` на handler-методах остаётся
  (транзакцию открывает `InboxKafkaListener`), но причина меняется с «CGLIB-прокси ломает
  диспетчер» на архитектурную (двойное открытие транзакции/неожиданная проксификация);
  CGLIB-прокси диспетчеру больше не мешает.
- Javadoc аннотаций `@InboxEventHandler`/`@InboxEventListener` и `InboxEventDispatcher` приводится
  в соответствие с новым инвариантом: убирается требование «метод должен быть `@Transactional`»
  и `@Transactional` из примера, описывается `@Order` с новым дефолтом, исправляются устаревшие
  ссылки (`InboxHandlerRegistry` → `InboxEventDispatcher`, `afterPropertiesSet` →
  `afterSingletonsInstantiated`, комментарии про `getSuperclass()` и `.order`).
- Поведение `dispatch()` не меняется: инвариант «успех не затирает Retryable», Fatal → break,
  wildcard-матрица `findHandlers`, семантика `idempotent` — сохраняются.

### Вне скоупа change

- Изменение логики `dispatch()`, `ProcessingOutcomeClassifier`, `InboxKafkaListener`, `InboxStore`.
- Перенос регистрации в `ApplicationListener`/`BeanPostProcessor` и другие альтернативные
  механизмы сверх перечисленных.
- Настройка DLQ для Fatal-исходов, поддержка других транспортов/хранилищ.
- Изменения на producer-стороне (outbox).

## Capabilities

### New Capabilities

- `inbox-event-dispatching`: регистрация и диспетчеризация handler-методов входящих событий —
  обнаружение `@InboxEventListener`-бинов, индексация `@InboxEventHandler`-методов по
  `(source, eventType)`, порядок вызова, прокси-/мета-аннотационная устойчивость, лайфсайкл
  инициализации. Сохраняемые инварианты поведения `dispatch()` входят в эту же capability.

### Modified Capabilities

(нет — существующих спецификаций в проекте пока нет)

## Impact

**Код (реализация):**

- `txbox-consumer/txbox-consumer-kafka/src/main/java/io/txbox/consumer/kafka/dispatcher/InboxEventDispatcher.java`
  — основной объект изменений (а, б, в-сортировка).
- `txbox-consumer/txbox-consumer-api/src/main/java/io/txbox/consumer/annotation/InboxEventHandler.java`
  — удаление поля `order()`.
- `txbox-consumer/txbox-consumer-starter/.../config/InboxAutoConfiguration.java` —
  проверка регистрации бина диспетчера под новый лайфсайкл (без изменения сигнатуры, если не потребуется).

**Тесты:**

- `txbox-consumer/txbox-consumer-kafka/src/test/java/io/txbox/consumer/kafka/dispatcher/InboxEventDispatcherTest.java`
  — адаптация инициализации под `SmartInitializingSingleton`, замена `order = ...` на `@Order`,
  пять новых кейсов: JDK-прокси, bridge-методы generics-интерфейса, мета-аннотация с `@AliasFor`,
  аннотация `@InboxEventHandler` только на интерфейсном методе, поздно созданный (`@Lazy`) listener.

**Примеры и документация:**

- `txbox-examples/*` — listeners (`OrderListener`, `OrderInboxListener`, `OrderBaristaListener`,
  `InventoryOrderListener`, `BaristaOrderListener`, `BaristaInventoryListener`) используют
  `@InboxEventHandler` без `order = ...`; проверить и при необходимости перейти на `@Order`.
- `README.md` — секция «Важно про `@InboxEventHandler`» и примеры: новая причина запрета
  `@Transactional`, описание `@Order`.
- `AGENTS.md` — переписанный инвариант про `@Transactional`.

**Зависимости:** только `spring-core`/`spring-context` (уже в транзитивных зависимостях
модулей) — новых зависимостей не добавляется.

**Совместимость:** breaking change API аннотации `@InboxEventHandler` (удаление `order()`) и
изменение дефолтного порядка вызова handler'ов (0 «первым» → `LOWEST_PRECEDENCE` «последним»).
Допустимо: проект исследовательский, внешних потребителей нет; примеры обновляются в этом же change.
