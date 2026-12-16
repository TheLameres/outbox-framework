# inbox-event-dispatching Specification

## Purpose

Регистрация и диспетчеризация обработчиков входящих событий inbox: обнаружение listener-бинов, индексация handler-методов по `(source, eventType)`, порядок их вызова и устойчивость к Spring-прокси и составным аннотациям.

## Requirements

### Requirement: Обнаружение handler-методов через user-класс бина

Диспетчер SHALL определять класс listener'а через Spring-механизм разрешения пользовательского класса (`ClassUtils.getUserClass`), а не через ручной обход суперкласса, чтобы handler-методы регистрировались для CGLIB-прокси, JDK-прокси (интерфейсных прокси) и scoped proxies.

#### Scenario: Handler за JDK-прокси регистрируется и вызывается

- **WHEN** listener-бин представлен JDK-прокси, реализующим интерфейс с аннотированным `@InboxEventHandler` методом, и приходит сообщение с соответствующими `source`/`eventType`
- **THEN** handler-метод найден в индексе и вызван с десериализованным payload

#### Scenario: Обычный (непроксированный) listener регистрируется как раньше

- **WHEN** listener — простой класс с `@InboxEventListener` и методами `@InboxEventHandler`
- **THEN** все его handler-методы зарегистрированы по ключам `(source, eventType)` без дубликатов

### Requirement: Резолвинг составных аннотаций handler'а

Диспетчер SHALL резолвить `@InboxEventHandler` через merged-аннотации (`AnnotatedElementUtils.findMergedAnnotation`), чтобы мета-аннотации над `@InboxEventHandler` и `@AliasFor`-переопределение `eventType` работали.

#### Scenario: Мета-аннотация с @AliasFor резолвится

- **WHEN** handler-метод помечен составной аннотацией, мета-аннотированной `@InboxEventHandler`, с `@AliasFor`-алиасом на `eventType`
- **THEN** handler регистрируется под eventType, заданным через алиас, и вызывается для сообщений этого типа

### Requirement: Выбор handler-методов с учётом иерархии типов

Диспетчер SHALL выбирать handler-методы через `MethodIntrospector.selectMethods` с резолвингом most-specific method, чтобы интерфейсные методы учитывались, а bridge-методы generics-интерфейсов не давали двойной регистрации.

#### Scenario: Generics-интерфейс без двойной регистрации

- **WHEN** listener реализует generics-интерфейс с handler-методом (компилятор генерирует bridge-метод)
- **THEN** handler зарегистрирован ровно один раз и вызван ровно один раз на сообщение

#### Scenario: Handler-метод объявлен в интерфейсе

- **WHEN** аннотация `@InboxEventHandler` стоит на методе интерфейса, который listener реализует
- **THEN** метод регистрируется и вызывается на целевом бине

### Requirement: Порядок вызова handler'ов через Spring @Order

Порядок вызова handler'ов одного `(source, eventType)` SHALL задаваться `@org.springframework.core.annotation.Order` на методе handler'а; поле `order()` в `@InboxEventHandler` REMOVED. Метод без `@Order` получает `Ordered.LOWEST_PRECEDENCE` (выполняется последним) — это осознанное изменение поведения: прежний дефолт `order = 0` означал «первым».

#### Scenario: Явный @Order задаёт порядок

- **WHEN** два handler'а одного eventType имеют `@Order(1)` и `@Order(2)`
- **THEN** handler с `@Order(1)` вызывается раньше handler'а с `@Order(2)`

#### Scenario: Отсутствие @Order — наименьший приоритет

- **WHEN** один handler помечен `@Order(1)`, а второй не имеет `@Order`
- **THEN** handler без `@Order` вызывается после handler'а с `@Order(1)`

### Requirement: Инициализация после создания всех singleton-бинов

Диспетчер SHALL строить индекс handler'ов и реестр доменных типов в коллбэке `SmartInitializingSingleton.afterSingletonsInstantiated()`, чтобы были видны все listener-бины, включая созданные поздно в фазе инициализации контекста.

#### Scenario: Поздно созданный listener-бин виден диспетчеру

- **WHEN** listener-бин инстанциируется после бина диспетчера в фазе инициализации контекста
- **THEN** его handler-методы всё равно зарегистрированы к моменту первого `dispatch()`

### Requirement: Инварианты поведения dispatch()

Семантика `dispatch()` SHALL сохраниться: успешный поздний handler не затирает ранее зафиксированный Retryable-исход; Fatal-исход прерывает обход оставшихся handler'ов (break); поиск handler'ов покрывает wildcard-матрицу `(source|"", eventType|"*")` без дубликатов; handler'ы с `idempotent = true` пропускаются для повторно доставленных messageId.

#### Scenario: Успех не затирает Retryable

- **WHEN** первый handler бросил retryable-исключение, а второй завершился успешно
- **THEN** `dispatch()` возвращает Retryable-исход

#### Scenario: Fatal прерывает обход

- **WHEN** handler бросил fatal-исключение, и за ним есть ещё handler'ы
- **THEN** `dispatch()` возвращает Fatal, оставшиеся handler'ы не вызываются

#### Scenario: Wildcard-матрица findHandlers

- **WHEN** сообщение приходит с `(source, eventType)`, и зарегистрированы handler'ы на точные и wildcard-комбинации ключа
- **THEN** вызываются все подходящие handler'ы ровно по одному разу каждый

#### Scenario: Идемпотентный handler пропускается для дубликата

- **WHEN** сообщение с messageId уже завершено в inbox приходит повторно (alreadyProcessed = true), и handler помечен `idempotent = true`
- **THEN** handler не вызывается, а handler'ы с `idempotent = false` выполняются

### Requirement: Аннотация @InboxEventHandler без поля order()

Аннотация `@InboxEventHandler` SHALL содержать только `eventType()` и `idempotent()`; упорядочение переносится на Spring `@Order`. Это breaking change API аннотации, допустимый для исследовательского проекта; все использования в примерах и тестах обновляются в рамках того же change.

#### Scenario: Компиляция примеров после удаления поля

- **WHEN** поле `order()` удалено из аннотации
- **THEN** модули `txbox-examples` и тесты диспетчера компилируются и проходят без использования `order = ...`
