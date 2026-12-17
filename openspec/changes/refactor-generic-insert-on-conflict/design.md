# Design

## Context

Текущий механизм — `PaymentRepositoryCustomImpl.saveOnConflictDoNothing` (`txbox-payment-service`): инжектится `EntityManager`, `unwrap(Session.class)`, `session.getCriteriaBuilder()` → `HibernateCriteriaBuilder`, `createCriteriaInsertValues(PaymentEntity.class)`, пути — из статической метамодели `PaymentEntity_` (11 полей), значения — геттеры сущности с хардкодом `PaymentStatus.CREATED`, конфликт — `conflictOnConstraint("uk_payment_client_idempotency").onConflictDoNothing()`, исполнение — `session.createMutationQuery(...).executeUpdate()`. Тест — `PaymentRepositoryCustomImplTest`: `@SpringBootTest(classes = PaymentServiceApplication.class)` + `@Import(TestContainersConfiguration.class)` (Testcontainers: PostgreSQL 17.6, Kafka 3.9.1, `@ServiceConnection`), `@Transactional @Rollback`, сид аккаунта и проверки через `JdbcTemplate`.

Проверенные факты API (Hibernate 7.4.13.Final, jakarta.persistence-api 3.2.0 — версии подтверждены по classpath модуля):
- `org.hibernate.Session extends SharedSessionContract, EntityManager` → `session.getMetamodel()` доступен напрямую.
- `HibernateCriteriaBuilder.createCriteriaInsertValues(Class<T>)` → `JpaCriteriaInsertValues<T>`; `JpaCriteriaInsert.setInsertionTargetPaths` имеет только перегрузки `Path<?>...` / `List<? extends Path<?>>` — перегрузки с `SingularAttribute` в 7.4.13 нет; `JpaCriteriaInsertValues.getTarget()` → `JpaRoot<T>` (из `JpaManipulationCriteria`).
- `HibernateCriteriaBuilder.value(@Nullable T value)` → `JpaExpression<T>` (null допускается сигнатурой), `values(Expression<?>...)` → `JpaValues`, `nullLiteral(Class<T>)` → `JpaExpression<T>`.
- jakarta метамодель: `ManagedType.getSingularAttributes()` (BASIC/MANY_TO_ONE/EMBEDDED; коллекции-ассоциации не возвращает), `Attribute.getJavaMember()` → `java.lang.reflect.Member`, `Attribute.getJavaType()`.

Мотивация — см. proposal.md (Why); требования — см. specs/payment-service-repository/spec.md.

## Goals / Non-Goals

**Goals:**

- Один переиспользуемый статический вход для «insert … on conflict do nothing» по любой сущности примера платежа, без per-entity списков колонок и значений.
- Полное совпадение SQL-семантики с текущим механизмом (в тестах шага 2 существующий тест репозитория остаётся зелёным).
- Тест механизма на реальном PostgreSQL (Testcontainers), покрывающий и null-поля, и enum-значение из сущности.

**Non-Goals:**

- Перенос в `txbox-jpa`/фреймворк, поддержка update/upsert (`DO UPDATE`), batch-вставки, embeddable/наследуемые сущности.
- Изменение `PaymentRepositoryCustomImpl` в шаге 1 (только шаг 2) и схемы БД.

## Decisions

### D1. Имя и сигнатура: `CriteriaInsertOnConflict.saveOnConflictDoNothing(Session, T, String)`

Пакет `io.txbox.payment.service.repository`, `final`-класс с приватным конструктором, статический метод:

```java
public static <T> int saveOnConflictDoNothing(Session session, T entity, String constraintName)
```

- **Session, а не EntityManager** (решение пользователя — рекомендация подтверждена сверкой с текущим кодом): весь метод — Hibernate criteria API (`org.hibernate.query.criteria.*`), и `Session` уже даёт всё нужное (`getCriteriaBuilder()` → `HibernateCriteriaBuilder`, `getMetamodel()` — см. проверенные факты). На шаге 2 `PaymentRepositoryCustomImpl` уже держит `EntityManager` и уже делает `unwrap(Session.class)` — callers' дифф нулевой; утилита не зависит от семантики `EntityManager.unwrap`.
- Имя метода совпадает с текущим публичным методом репозитория — на шаге 2 тело вызова меняется минимально.
- Альтернатива (EntityManager-параметр с unwrap внутри) отклонена: добавляет зависимость утилиты от jakarta-обёртки и лишний шаг в вызове на шаге 2; выигрыша нет, т.к. утилита всё равно не работает без Hibernate-сессии.

### D2. Инференс цели и значений по runtime-метамодели

Скелет метода:

```java
var criteriaBuilder = session.getCriteriaBuilder();
var criteriaInsertValues = criteriaBuilder.createCriteriaInsertValues(entityClass); // unchecked cast entity.getClass()
var target = criteriaInsertValues.getTarget();
var attributes = List.copyOf(session.getMetamodel().entity(entityClass).getSingularAttributes());
criteriaInsertValues.setInsertionTargetPaths(
        attributes.stream().map(attr -> (Path<?>) target.get(attr)).toArray(Path<?>[]::new));
criteriaInsertValues.values(criteriaBuilder.values(
        attributes.stream().map(attr -> criteriaBuilder.value(fieldValue(entity, attr)))
                .toArray(Expression<?>[]::new)));
criteriaInsertValues.onConflict(criteriaInsertValues.createConflictClause()
        .conflictOnConstraint(constraintName).onConflictDoNothing());
return session.createMutationQuery(criteriaInsertValues).executeUpdate();
```

- **`metamodel.entity(...)`** (не `managedType`) — fail-fast, если передана не сущность; вставка по определению target'ит entity.
- **Все singular-атрибуты, включая `id`/`createdAt`/`updatedAt`** — по брифу; для `PaymentEntity` это 13 полей против 11 в текущем impl: добавляются nullable `rejectionReason` и `providerPaymentId`, у колонок нет DEFAULT, поэтому вставка NULL даёт идентичную строку в БД. `history` (`@OneToMany`) метамодель в `getSingularAttributes()` не возвращает — исключение ассоциаций автоматическое.
- **Порядок**: `getSingularAttributes()` возвращает `Set` без гарантии порядка → сначала `List.copyOf(...)`, пути и значения строятся из одного и того же списка — пары колонка↔значение всегда согласованы.
- **Значения из entity**: property access — геттер по конвенции (`get` + имя атрибута с заглавной буквы) ищется через `entityClass.getMethod(...)`, значение — `method.invoke(entity)` (у сущностей проекта Lombok-геттеры; приватные поля не читаются, `setAccessible` не нужен). Если метамодель атрибута даёт property access, `attribute.getJavaMember()` — сразу `Method`, использовать его вместо конвенции. Enum (`status`) попадает как значение геттера сущности — хардкод `CREATED` исчезает; null-поля → `value(null)`.
- **Null-литерал**: `value(@Nullable T)` допускает null по сигнатуре; типизация на insert-values резолвится по целевому пути колонки. Fallback, если Hibernate отклонит untyped null (проверяется тестом шага 1 — сущность с null `rejectionReason`/`providerPaymentId`): для null-атрибутов — `criteriaBuilder.nullLiteral(attribute.getJavaType())` (тоже `Expression<?>`, принимается `values(...)`); семантика идентична.
- **Ограничение property access**: утилита рассчитана на стандартные геттеры — `shortcut: boolean-атрибуты с is-префиксом и @AccessType-исключения не поддерживаются; при появлении таких сущностей в проекте расширить резолв геттера.`

### D3. `PaymentRepositoryCustomImpl` в шаге 1 не трогается

Текущий impl остаётся рабочим эталоном поведения; шаг 2 (отдельная задача, сейчас не выполняется) переключает его на `CriteriaInsertOnConflict.saveOnConflictDoNothing(session.unwrap-результат, entity, "uk_payment_client_idempotency")`, удаляет `getTargetPath`/`getValues` и импорт `PaymentEntity_`. Javadoc-предусловие остаётся на интерфейсе `PaymentRepositoryCustom` (дублирует javadoc утилиты — приемлемо: контракт репозитория для читателя).

### D4. Тест — Testcontainers по образцу существующего

Новый тест-класс `CriteriaInsertOnConflictTest` в `src/test/java/io/txbox/payment/service/repository/`:

- Аннотации и properties — копия `PaymentRepositoryCustomImplTest` (`@SpringBootTest(classes = PaymentServiceApplication.class, ...)` + `@Import(TestContainersConfiguration.class)`); Docker обязателен (AGENTS §4).
- `@Transactional @Rollback`; `@Autowired EntityManager` → `unwrap(Session.class)` в тесте; подготовка `PaymentEntity` через `PaymentEntity.create(...)` + `setId/setCreatedAt/setUpdatedAt` (предусловие по D2), сид аккаунта `acc-tight` через `JdbcTemplate` (как в существующем тесте).
- Проверки: первая вставка через утилиту → `isNotZero()`; повтор с той же сущностью → `isZero()`; чтение строки через `JdbcTemplate` — `status` равен значению из сущности (`CREATED`, задан фабрикой — не хардкодом утилиты), nullable-колонки `rejection_reason`/`provider_payment_id` = `NULL`, `created_at` близко к заданному (допуск 1 мс — как в существующем тесте из-за микросекунд timestamptz).
- Команда: `mvn -pl txbox-examples/txbox-payment-example/txbox-payment-service -am test`.

### D5. Java 25 стиль

По правилу проекта (`java-25-guideline-thelameres`): `var` внутри методов, Stream API для маппинга атрибутов в пути/значения (см. D2), никаких циклов и лишних абстракций; класс — `final`, единственный публичный член — статический метод.

## Risks / Trade-offs

- [Hibernate может отклонить untyped null-литерал в insert-values] → тест шага 1 намеренно вставляет сущность с null-полями; зафиксирован двухступенчатый fallback в D2 (`nullLiteral(тип)` → пропуск null-атрибутов с параллельным построением путей/значений — для nullable-колонок без DEFAULT эквивалентно).
- [Рефлексия на каждое поле] → микросекунды на 13 полей; вызовы редкие (идемпотентная вставка платежа), оптимизация не нужна. Кэширование по классу не делается (YAGNI).
- [Только стандартные геттеры] → сущности проекта покрыты Lombok-геттерами; `is`-префикс/`@AccessType` не поддерживаются — shortcut-пометка в D2.
- [@Incubating API `JpaCriteriaInsert*`] → уже используется текущим impl в проде примера; новая поверхность API минимальна и того же класса рисков.

## Migration Plan

Шаг 1 добавляет класс и тест — обратимый удалением двух файлов, существующий код не меняется. Шаг 2 (позже) меняет только тело одного метода репозитория; откат — возврат локального построения путей/значений из git-истории. Схема БД и данные не затрагиваются ни на шаге.

## Open Questions

Нет: имя класса и сигнатура зафиксированы (D1), поведение null-полей покрыто тестом и fallback-цепочкой (D2), порядок работ зафиксирован в tasks.md.
