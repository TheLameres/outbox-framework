# Design

## Context

`InboxEventDispatcher` (327 строк, `txbox-consumer/txbox-consumer-kafka/.../dispatcher/`) — единственный
объект изменений по механике регистрации. Сейчас: `InitializingBean.afterPropertiesSet()` →
`initializeHandlers()` берёт бины через `getBeansWithAnnotation(InboxEventListener.class)`, класс
резолвит ручным `getSuperclass()` (строки ~90–97), методы — `getDeclaredMethods()` +
`method.getAnnotation(...)` (строки ~101–103), порядок — кастомное `order()` из аннотации
(строки ~106, 117, 317). Бин диспетчера создаётся в `InboxAutoConfiguration` (строки ~47–50) —
сигнатуру конструктора менять не требуется. Тест `InboxEventDispatcherTest` конструирует
диспетчер вручную и вызывает коллбэк лайфсайкла напрямую (строка ~110) — точка адаптации под (б).
Мотивация и скоуп — см. proposal.md; требования поведения — см. specs/inbox-event-dispatching/spec.md.

Ограничение зависимостей: `txbox-consumer-kafka` тянет `spring-core`/`spring-context` транзитивно
(chрез `spring-kafka`), но `spring-aop` в зависимостях нет — добавлять его ради `AopUtils` не хотим.

## Goals / Non-Goals

**Goals:**

- Убрать всю ручную рефлексию диспетчера на идиоматичные Spring-утилиты (`spring-core`).
- Регистрация handler'ов устойчива к CGLIB-прокси, JDK-прокси, bridge-методам и мета-аннотациям.
- Порядок вызова — Spring `@Order` с идиоматичным дефолтом `LOWEST_PRECEDENCE`.
- Лайфсайкл регистрации — `SmartInitializingSingleton` (все singleton'ы уже созданы).
- Инварианты `dispatch()` и wildcard-матрица не тронуты.

**Non-Goals:**

- Не меняем `dispatch()`, `invokeHandler`, `deserializePayload`, `unwrap`, `ProcessingOutcomeClassifier`.
- Не вводим `BeanPostProcessor`/`SmartInitializingSingleton`-инфраструктуру за пределами диспетчера.
- Не добавляем новых зависимостей (в частности, `spring-aop` не подключаем).
- Не трогаем `InboxAutoConfiguration` кроме проверки, что бин остаётся корректным (меняется только
  интерфейс лайфсайкла диспетчера, не его конструктор).

## Decisions

### 1. User-класс бина: `ClassUtils.getUserClass` + fallback на интерфейсы JDK-прокси

Резолвим класс через `org.springframework.util.ClassUtils.getUserClass(bean)`. Это покрывает
CGLIB (и scoped proxies, которые по умолчанию class-based). Нюанс: `getUserClass` НЕ разворачивает
`java.lang.reflect.Proxy` — для JDK-прокси он вернёт класс прокси как есть. Поэтому дополняем
fallback: если результатый класс — JDK proxy (`Proxy.isProxyClass`) и на нём не нашлись
handler-аннотации, обходим его интерфейсы тем же `MethodIntrospector` (аннотации
`@InboxEventListener`/`@InboxEventHandler` в этом сценарии стоят на интерфейсе; классовую
аннотацию `@InboxEventListener` читать тоже с интерфейсов — иначе `sourceFilter` не резолвится
и listener будет пропущен, и fallback на интерфейсы для методов никогда не выполнится). Вызов
`method.invoke(bean, args)` остаётся корректным: прокси реализует интерфейс, интерфейсный метод
invocable на прокси-инстансе.

Предположение, подтверждаемое тестом 3.5: `context.getBeansWithAnnotation(InboxEventListener.class)`
находит JDK-прокси-бин с аннотацией на интерфейсе (`findAnnotationOnBean` использует
`MergedAnnotations` с `TYPE_HIERARCHY`). Если не так — резолв типа бина до выборки (например,
`findAnnotationOnBean` по каждому `beanName`).

Альтернативы: `AopUtils.getTargetClass` / `AopProxyUtils.ultimateTargetClass` — отвергнуты: требуют
`spring-aop`, которого нет в модуле, и в тестовом кейсе прокси создаётся вручную через
`java.lang.reflect.Proxy` (AopUtils его всё равно не разворачивает — он работает с Spring AOP proxies).

### 2. Поиск методов: `MethodIntrospector.selectMethods` с most-specific lookup

Обход методов — `org.springframework.core.MethodIntrospector.selectMethods(targetClass, lookup)`
с `MethodIntrospector.MethodLookup` по умолчанию (для обычного класса вернёт most-specific method,
разворачивая bridge-методы generics-реализаций к «своему» методу). Lookup-фильтр:
`AnnotatedElementUtils.findMergedAnnotation(method, InboxEventHandler.class) != null`, причём
аннотация ищется и на самом методе, и на его интерфейсном «исходнике»: если аннотация стоит только
на интерфейсном методе, а most-specific — классовый без аннотации, метод всё равно регистрируется
(спек-сценарий «Handler-метод объявлен в интерфейсе» требует регистрации; кейс покрывается тестом 3.6).

Это решает две проблемы разом: интерфейсные методы учитываются, bridge-методы схлопываются к
most-specific — двойной регистрации нет. Для JDK-прокси fallback на интерфейсы (см. решение 1)
проходит тем же `selectMethods`.

Альтернатива: вручную фильтровать `method.isBridge()` и обходить интерфейсы — отвергнута: это та же
ручная рефлексия, которую мы и убираем; `MethodIntrospector` уже решает эти краевые случаи.

### 3. Чтение аннотации: `AnnotatedElementUtils.findMergedAnnotation`

Заменяет `method.getAnnotation(...)`: поддерживает мета-аннотации над `@InboxEventHandler` и
`@AliasFor`-алиасы на `eventType`/`idempotent`. Merged-аннотация возвращает
`@InboxEventHandler`-инстанс с уже резолвленными алиасами — дальше код читает
`eventType()`/`idempotent()` как раньше, без изменения модели `HandlerMethod`.

### 4. Лайфсайкл: `SmartInitializingSingleton.afterSingletonsInstantiated()`

`InitializingBean` срабатывает в момент создания бина диспетчера — listener-бины, созданные позже
(или через lazy-фабрики), пропустили бы регистрацию. `SmartInitializingSingleton` гарантирует, что
все singleton'ы уже инстанциированы. Диспетчер реализует этот интерфейс вместо `InitializingBean`;
тело коллбэка — те же `initializeHandlers()` + `initializeRegisteredTypes()`.

В тестах диспетчер создаётся вручную после `ctx.refresh()`, поэтому коллбэк вызывается напрямую:
`dispatcher.afterSingletonsInstantiated()` вместо `afterPropertiesSet()` — поведение теста не меняется.

Альтернатива: `ApplicationListener<ContextRefreshedEvent>` — отвергнута: лишний event-механизм там,
где есть прямой лайфсайкл-интерфейс; событие не гарантированно приходит в не-SpringBoot контекстах
и в ручных тестах требует эмуляции.

### 5. Порядок: `@Order` на методе + `AnnotationAwareOrderComparator`-совместимая сортировка

Поле `order()` удаляется из `@InboxEventHandler`. При регистрации читаем значение с метода:
`AnnotatedElementUtils.findMergedAnnotation(method, Order.class)` → значение, либо
`Ordered.LOWEST_PRECEDENCE`, если аннотации нет. `HandlerMethod` хранит `int order` как раньше;
сортировка в `initializeHandlers()` и `findHandlers()` остаётся стабильной
`Comparator.comparingInt(order)` — семантика совпадает с `AnnotationAwareOrderComparator`
(модульные `@Priority`/javax не поддерживаем осознанно: методы handler'ов, не бины-компоненты).

Осознанное изменение поведения: дефолт был «0 = первым», стал «LOWEST_PRECEDENCE = последним».
Это зафиксировано в спеке (Requirement «Порядок вызова handler'ов через Spring @Order») и будет
отражено в README. Существующие тесты диспетчера, задававшие порядок, переводятся на `@Order`.

### 6. Инвариант AGENTS.md переписывается, ограничение остаётся

Запрет `@Transactional` на handler-методах сохраняется (транзакцию открывает `InboxKafkaListener`,
и вся обработка — включая отметку в inbox — должна идти в одной TX). Меняется обоснование: раньше
причиной было «CGLIB-прокси лишает диспетчер аннотаций» — после (а) диспетчер прокси-устойчив.
Новая формулировка: архитектурная — `@Transactional` на методе создаёт вторую транзакционную
границу и лишнюю проксификацию внутри уже открытой TX listener'а, что ломает семантику
«обработка + inbox-отметка в одной транзакции». Правим AGENTS.md и параллельный абзац в README.md
(секция «Важно про `@InboxEventHandler`») и `openspec/config.yaml` (context) — зафиксировать в
tasks.

## Risks / Trade-offs

- [Дефолтный порядок меняется (0 → LOWEST_PRECEDENCE)] → Задокументирован как breaking change
  поведения в proposal и спеке; все использования `order = ...` в тестах обновляются; примеры
  (`txbox-examples`) не используют `order` — проверяем grep'ом, при наличии переводим на `@Order`.
- [JDK-прокси резолвинг через fallback на интерфейсы не покрывает экзотические прокси
  (например, декораторы без интерфейсов)] → Осознанный trade-off: скоуп — CGLIB + JDK proxy +
  scoped proxies; остальное — открытый вопрос, не блокирующий.
- [`MethodIntrospector.selectMethods` на классе с handler-методом, объявленным и в классе, и в
  интерфейсе, может выбрать не тот метод, где стоит аннотация] → Спека требует регистрации метода
  (сценарий «Handler-метод объявлен в интерфейсе»), поэтому lookup ищет merged-аннотацию и на самом
  методе, и на его интерфейсном «исходнике»; кейс покрывается тестом 3.6, при расхождении lookup
  уточняется.
- [`getBeansWithAnnotation(InboxEventListener.class)` может не находить JDK-прокси-бин с аннотацией
  на интерфейсе] → `findAnnotationOnBean` использует `MergedAnnotations` с `TYPE_HIERARCHY`, что
  должно покрывать интерфейсы; предположение подтверждается тестом 3.5. При расхождении — резолв
  типа бина до выборки (например, `findAnnotationOnBean` по каждому `beanName`).
- [Удаление `order()` — breaking change API] → Проект исследовательский, внешних потребителей
  нет; миграция — grep по `@InboxEventHandler` в examples/README и замена на `@Order`.

## Migration Plan

Одноразовый, без поэтапного развёртывания (библиотека + внутренние примеры):

1. Обновить аннотацию (удалить `order()`), диспетчер (а, б, в), тесты — одним коммит-слоем.
2. Прогрепать `order\s*=` по репозиторию → перевести оставшиеся использования на `@Order`.
3. Обновить README.md, AGENTS.md, `openspec/config.yaml` (context-инвариант).
4. Полный прогон `mvn clean install` (Docker для интеграционных Testcontainers-тестов).
Откат — revert коммитов change; состояния БД/Kafka не затрагиваются, миграции данных нет.

## Open Questions

- Нужен ли fallback-обход для других видов прокси (scoped interface-based proxies с
  `proxyTargetClass = false`)? Скоуп покрывает заявленные кейсы; расширение — по факту появления.
- Должен ли диспетчер логировать предупреждение при handler без `@Order`, чтобы явить новый
  дефолт? Мелочь, решается при реализации, не меняет спеку.
