# Proposal

## Why

Подсистема criteria-insert + ON CONFLICT в модуле `txbox-payment-service` сейчас размазана по пакетам: контракты и реализации лежат вперемешку в `repository/` и `repository/conflict/`, при этом в git висит незавершённый staged-rename `CriteriaInsertOnConflict → CriteriaInsertOnConflictImpl` (интерфейс и Impl пока в одном пакете). Разделение на `conflict/api` и `conflict/impl` (с подпакетом `hibernate`) наводит порядок до коммита фичи и устраняет риск дублей интерфейс/Impl.

## What Changes

- **Только перемещение классов по пакетам.** Нулевое изменение поведения, кроме двух санкционированных решений ниже. Содержательное решение №1 (выявлено полным mvn-прогоном): пара fragment-интерфейс+impl — `CriteriaInsertOnConflict` + `CriteriaInsertOnConflictImpl` — это фасад всей подсистемы conflict и возвращается в фасадный корень `repository/conflict/`, где они лежат вместе в одном пакете (инвариант Spring Data naming-convention discovery ищет реализацию в пакете fragment-интерфейса; детали — design.md, решение 5, задачи 3.5–3.7). Промежуточный вариант с @Bean-регистрацией фрагмента в `OnConflictConfiguration` отклонён — @Bean-метод удалён, конфигурация остаётся с двумя исходными бинами.
- Содержательное решение №2 (выявлено полным mvn-прогоном после @Bean-фикса): подсистема возвращает impl к контракту «вызывающий заполняет идентификаторы и временные метки; повторный prePersist не затирает значения» — `prePersist` заполняет только отсутствующие значения (id/createdAt/updatedAt) и не затирает установленные вызывающим (design.md решение 7, задача 3.8). Api и тесты не меняются.
- Создаются пакеты `repository/conflict/` (фасадный корень), `repository/conflict/api/`, `repository/conflict/impl/`, `repository/conflict/impl/hibernate/` (base `src/main/java/io/txbox/payment/service/repository`).
- Перенос API-типов из `repository/conflict/` (9 классов: `OnConflict`, `OnConflictAction`, `OnConflictAssignment`, `OnConflictBuilder`, `OnConflictUpdateBuilder`, `OnConflictValue`, `OnConflictValues`, `ExcludedValue`, `LiteralValue`) и из `repository/` (2 интерфейса: `EntityIdentifierGenerator`, `EntityLifecycleExecutor`) в `conflict/api/`; fragment-пара `CriteriaInsertOnConflict` + `CriteriaInsertOnConflictImpl` едет в фасадный корень `repository/conflict/` (naming-convention discovery, см. первый пункт).
- Перенос реализаций из `repository/conflict/` (7 классов: `DefaultOnConflictAssignment`, `DefaultOnConflictBuilder`, `DefaultOnConflictUpdateBuilder`, `DoNothingOnConflictAction`, `DoUpdateOnConflictAction`, `OnConflictBuilderFactory`, `OnConflictConfiguration`) и из `repository/` (`HibernateEntityIdentifierGenerator`, `HibernateEntityLifecycleExecutor`) + `HibernateOnConflictExecutor` из `repository/conflict/` в `conflict/impl/hibernate/` (без `CriteriaInsertOnConflictImpl` — он едет в фасадный корень `conflict/`).
- Тесты зеркалят новые пакеты (base `src/test/java/io/txbox/payment/service/repository`): `CriteriaInsertOnConflictTest` — в тестовом `conflict/` рядом с фасадной парой; `HibernateEntityIdentifierGeneratorTest`, `JpaEntityLifecycleExecutorTest` — в `conflict/impl/hibernate/` рядом с тестируемыми классами; `PaymentRepositoryCustomImplTest` остаётся в `repository`.
- Обновление ссылок (imports) в неперемещённых файлах, которые ссылаются на перемещённые типы: `PaymentRepository`, тесты.
- Создаются четыре `package-info.java` с кратким русскоязычным javadoc для новых пакетов (`conflict/` — фасадный обзор подсистемы, `conflict/api/`, `conflict/impl/`, `conflict/impl/hibernate/`) (пользовательское требование; детали в design.md, раздел «Документация») + точечная правка javadoc в `conflict/api/` и `conflict/impl/hibernate/` после возврата fragment-пары в фасадный корень; `repository/package-info.java` не создаётся (решение пользователя).
- Неявных **BREAKING**-изменений нет: это пример (`txbox-examples`), публичный API фреймворка не затрагивается.

## Capabilities

Изменение поведения отсутствует (чистый рефакторинг пакетов), поэтому change объявлен `skip_specs: true` — delta-спеки не создаются.

### New Capabilities

Нет.

### Modified Capabilities

Нет.

## Impact

- Код: только `txbox-examples/txbox-payment-example/txbox-payment-service` (main + test деревья пакетов `io.txbox.payment.service.repository`).
- Сборка/тесты: затрагивается компиляция модуля; приёмка — зелёный `mvn -pl txbox-examples/txbox-payment-example/txbox-payment-service -am test` (требует Docker для Testcontainers), включая зелёный `PaymentRepositoryCustomImplTest` — контракт временных меток по задаче 3.8.
- Git: после переноса зафиксировать корректное финальное состояние незавершённого staged-rename (пара fragment'а — интерфейс `CriteriaInsertOnConflict` и `CriteriaInsertOnConflictImpl` — в пакете `repository/conflict/`, разные имена, дублей нет).
- Вне скоупа: любые изменения поведения, сигнатур; правки существующего javadoc; переписывание `PaymentRepositoryCustomImpl` на `CriteriaInsertOnConflict`; правки вне модуля `txbox-payment-service` (кроме отсутствия — ссылки на перемещаемые типы за пределами модуля не обнаружены).

## Non-Goals

- README-раздел по подсистеме не создаётся: подсистема планируется к переносу в отдельный git-модуль, документация живёт в javadoc (`package-info.java`).
- Любое изменение поведения, сигнатур, имён, аннотаций; правки существующего javadoc (новые `package-info.java` — в скоупе).
