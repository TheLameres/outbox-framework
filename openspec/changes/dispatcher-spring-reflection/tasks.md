# Tasks

## 1. Аннотации: удаление order() и javadoc

- [x] 1.1 Удалить поле `order()` (вместе с javadoc) из `txbox-consumer/txbox-consumer-api/src/main/java/io/txbox/consumer/annotation/InboxEventHandler.java`; проверка: `mvn -pl txbox-consumer/txbox-consumer-api compile` зелёный.
- [x] 1.2 Grep `order\s*=` рядом с `@InboxEventHandler` по репозиторию (src/main, src/test, README.md): зафиксировать все места, использующие `@InboxEventHandler(..., order = N)`, — они будут переведены на `@Order` в задачах 3.2 и 4.1. Важно: искать именно в контексте `@InboxEventHandler`, а не глобально по всем `order\s*=` — иначе ложные совпадения (`OrderService.java:71`, `OrderTest.java`). Проверка: список совпадает с ожидаемым (тест диспетчера + примеры, если есть).
- [x] 1.3 Привести javadoc обеих аннотаций в соответствие с новым инвариантом (они сейчас противоречат переписываемому инварианту): в `InboxEventHandler.java` убрать «Метод должен быть `@Transactional`» (строки 13–14) — заменить на архитектурное обоснование запрета (транзакцию открывает `InboxKafkaListener`, handler исполняется внутри неё; `@Transactional` на методе создаёт вторую TX-границу и лишнюю проксификацию) и описать `@org.springframework.core.annotation.Order` на методе с новым дефолтом `Ordered.LOWEST_PRECEDENCE`; в `InboxEventListener.java` убрать `@Transactional` из примера (строки 18–20) и заменить устаревшее имя `InboxHandlerRegistry` на фактический компонент `InboxEventDispatcher` (строка 9). Проверка: javadoc не противоречит обновлённому инварианту AGENTS.md (задача 4.3) и спеке (Requirement «Порядок вызова handler'ов через Spring @Order»).

## 2. Диспетчер: Spring-утилиты вместо ручной рефлексии (а + б)

- [x] 2.1 Единый шаг-резолв целевого типа и аннотаций listener'а (заменяет ручной `getSuperclass()`-fallback и `getAnnotation`), синхронно с design.md (Decisions 1–3):
  - user-класс через `ClassUtils.getUserClass(bean)`;
  - если `Proxy.isProxyClass(userClass)` — fallback на `getInterfaces()`: классовую аннотацию `@InboxEventListener` читать с интерфейсов (она стоит на интерфейсе, на классе `$Proxy` её нет — иначе `sourceFilter` не резолвится и listener будет пропущен) и обход handler-методов делать по интерфейсам тем же `MethodIntrospector` (шаг 2.2);
  - `@InboxEventListener` и `@InboxEventHandler` читать через `AnnotatedElementUtils.findMergedAnnotation` (мета-аннотации, `@AliasFor` на `eventType`/`idempotent`).
  Кодеру подтвердить тестом 3.5 предположение: `context.getBeansWithAnnotation(InboxEventListener.class)` находит JDK-прокси-бин с аннотацией на интерфейсе (`findAnnotationOnBean` использует `MergedAnnotations` с `TYPE_HIERARCHY`); если не так — резолвить тип бина до выборки (например, `findAnnotationOnBean` по каждому `beanName`). Проверка: существующие тесты `InboxEventDispatcherTest` (после адаптации 3.1–3.2) зелёные; кейсы 3.4 (мета-аннотация) и 3.5 (JDK-прокси) зелёные.
- [x] 2.2 Заменить обход `targetClass.getDeclaredMethods()` на `MethodIntrospector.selectMethods(targetClass, lookup)` с фильтром по merged-аннотации; убедиться, что most-specific method разворачивает bridge-методы без дублей. Lookup должен искать аннотацию и на самом методе, и на его интерфейсном «исходнике»: если `@InboxEventHandler` стоит только на интерфейсном методе, а most-specific — классовый без аннотации, метод всё равно регистрируется (спек-сценарий «Handler-метод объявлен в интерфейсе»). Проверка: кейсы 3.3 (bridge-методы) и 3.6 (аннотация на интерфейсном методе) зелёные.
- [x] 2.3 Заменить `InitializingBean` на `SmartInitializingSingleton`: `afterPropertiesSet()` → `afterSingletonsInstantiated()` (тело коллбэка без изменений — те же `initializeHandlers()` + `initializeRegisteredTypes()`). Проверка: бин создаётся `InboxAutoConfiguration` без изменения конструктора; `mvn -pl txbox-consumer/txbox-consumer-starter -am compile` зелёный.
- [x] 2.4 Привести javadoc и комментарии диспетчера в соответствие с (а, б, в): `InboxEventDispatcher.java:25` — `{@link #afterPropertiesSet()}` → `afterSingletonsInstantiated()`; `:37` — «via `@InboxEventHandler.order`» → чтение `@Order` с метода, дефолт `LOWEST_PRECEDENCE`; `:84–85` — комментарий про `getSuperclass()` → новый резолв (`ClassUtils.getUserClass` + fallback на интерфейсы JDK-прокси); `:316` — комментарий про `.order` → `@Order` с метода. Проверка: javadoc не ссылается на удалённые механизмы.

## 3. Тесты диспетчера: адаптация + пять новых кейсов

- [x] 3.1 Адаптировать `InboxEventDispatcherTest.setUp()` под новый лайфсайкл: вызывать `dispatcher.afterSingletonsInstantiated()` вместо `afterPropertiesSet()`. Проверка: все существующие тесты зелёные.
- [x] 3.2 Перевести все `order = N` в тестовых listener'ах на `@org.springframework.core.annotation.Order(N)` на методах; добавить кейс «handler без `@Order` вызывается после handler'а с `@Order(1)`» (дефолт `LOWEST_PRECEDENCE`). Проверка: тест `exactSourceAndAnySourceHandlers_bothInvoked_orderedByOrder` и новый кейс зелёные.
- [x] 3.3 Новый тест: listener реализует generics-интерфейс с `@InboxEventHandler`-методом → регистрация ровно один раз, вызов ровно один раз (bridge-методы не дублируют). Проверка: тест зелёный.
- [x] 3.4 Новый тест: составная аннотация, мета-аннотированная `@InboxEventHandler`, с `@AliasFor` на `eventType` → handler регистрируется под алиасом и вызывается. Проверка: тест зелёный.
- [x] 3.5 Новый тест: listener за JDK-прокси (`java.lang.reflect.Proxy`, аннотации `@InboxEventListener` и `@InboxEventHandler` на интерфейсе) → handler регистрируется и вызывается с десериализованным payload. Тест же подтверждает предположение из 2.1 про `getBeansWithAnnotation` / `TYPE_HIERARCHY`. Проверка: тест зелёный.
- [x] 3.6 Новый тест: plain-класс listener'а — реализация метода в классе, аннотация `@InboxEventHandler` только на интерфейсном методе → метод регистрируется и вызывается на целевом бине (спек-сценарий «Handler-метод объявлен в интерфейсе»). Проверка: тест зелёный; при расхождении — скорректировать lookup (шаг 2.2), чтобы аннотация искалась и на методе, и на его интерфейсном «исходнике».
- [x] 3.7 Новый тест: listener-бин, созданный поздно в фазе инициализации контекста (например, `@Lazy` listener — диспетчер обнаруживает его через `getBeansWithAnnotation` в `afterSingletonsInstantiated()`) → handler зарегистрирован к моменту первого `dispatch()` (спек-сценарий «Поздно созданный listener-бин виден диспетчеру»). Проверка: тест зелёный.

## 4. Примеры и документация

- [x] 4.1 Проверить listeners в `txbox-examples` (`OrderListener`, `OrderInboxListener`, `OrderBaristaListener`, `InventoryOrderListener`, `BaristaOrderListener`, `BaristaInventoryListener`) и `FlakyPingListener` в тестах starter'а: где используется `order = ...` — заменить на `@Order`; где нет — убедиться, что поведение не зависит от порядка (дефолт сменился на `LOWEST_PRECEDENCE`). Проверка: `mvn -pl txbox-examples/txbox-full-example,txbox-examples/txbox-coffeeshop-example -am compile` зелёный, grep `order\s*=` рядом с `@InboxEventHandler` пуст.
- [x] 4.2 Обновить README.md: секция «Важно про `@InboxEventHandler`» — новая архитектурная причина запрета `@Transactional` (вторая TX-граница, не CGLIB); пример с `@InboxEventHandler` дополнить примечанием про `@Order` и новый дефолт. Проверка: текст согласован с спекой (Requirement «Порядок вызова handler'ов через Spring @Order»).
- [x] 4.3 Переписать инвариант в AGENTS.md (п. 3): ограничение «без `@Transactional`» остаётся, причина — архитектурная (единая TX с inbox-отметкой, открываемая `InboxKafkaListener`); убрать упоминание CGLIB-прокси как причины. Проверка: инвариант не противоречит новому поведению диспетчера.
- [x] 4.4 Синхронно обновить context в `openspec/config.yaml` (тот же инвариант про `@Transactional`). Проверка: текст совпадает по смыслу с AGENTS.md.

## 5. Интеграционная проверка (выполняет отдельный субагент tester)

- [ ] 5.1 Полный прогон `mvn clean install` всего реактора зелёный; интеграционные тесты (`txbox-consumer-starter`, примеры) требуют запущенный Docker (Testcontainers: PostgreSQL + Kafka). Проверка: сборка зелёная, ни один тест не пропущен из-за отсутствия Docker без явной пометки.

## Workflow follow-up

- Archive the change after the project's review requirements are satisfied.
- Verify the archived result.
