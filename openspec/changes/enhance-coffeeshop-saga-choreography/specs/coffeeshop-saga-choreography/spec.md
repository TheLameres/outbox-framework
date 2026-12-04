# Spec Delta

## Purpose

Определяет наблюдаемую хореографию кофейни поверх TxBox: ручное приготовление, устойчивые к рестарту таймауты, списание и компенсацию резервов, а также безопасную обработку повторных, ранних и поздних событий без центрального оркестратора.

## ADDED Requirements

### Requirement: Успешный сценарий заканчивается READY

Система SHALL переводить заказ по пути `PLACED → CONFIRMED → PREPARING → READY` по доменным событиям складов и бариста. `READY` MUST быть терминальным; переходы в `CANCELLED` и `COMPLETED` из `READY` MUST отсутствовать.

#### Scenario: Ручной happy path

- **WHEN** клиент оформил заказ, склад зарезервировал ингредиенты, бариста вручную начал и успешно завершил приготовление
- **THEN** заказ последовательно становится `CONFIRMED`, `PREPARING`, `READY`, после чего его статус и отсутствие причины ошибки больше не изменяются

#### Scenario: Выдача не продолжает сагу

- **WHEN** заказ достиг `READY`
- **THEN** система не предлагает оплату, выдачу или переход в `COMPLETED` и не публикует `order.completed`

### Requirement: Бариста управляет тикетом вручную

По `inventory.reserved` система SHALL только создать один тикет `QUEUED`. Начало, успех и ошибка MUST выполняться отдельными ручными действиями и публиковать соответственно `barista.drink-started`, `barista.drink-prepared`, `barista.drink-failed`; автоматическое завершение MUST отсутствовать.

#### Scenario: Тикет ждёт человека

- **WHEN** обработано `inventory.reserved` и бариста ещё не выполнил действие
- **THEN** существует один тикет `QUEUED`, а `barista.drink-prepared` и `barista.drink-failed` не опубликованы

#### Scenario: Начало приготовления

- **WHEN** бариста начинает тикет `QUEUED`
- **THEN** тикет становится `PREPARING`, публикуется `barista.drink-started`, а заказ после обработки события становится `PREPARING`

#### Scenario: Успех или ошибка

- **WHEN** бариста завершает тикет `PREPARING` успехом либо ошибкой с непустой причиной
- **THEN** тикет становится соответственно `PREPARED` либо `FAILED` и публикуется ровно одно соответствующее событие

#### Scenario: Недопустимое ручное действие

- **WHEN** бариста пытается изменить тикет, состояние которого не допускает выбранное действие
- **THEN** операция отклоняется, терминальный статус не меняется и новое доменное событие не публикуется

### Requirement: Склад атомарно резервирует или отклоняет заказ

Склад SHALL резервировать все ингредиенты заказа одной локальной транзакцией и публиковать `inventory.reserved`. При нехватке он MUST оставить остатки без частичного резерва и опубликовать `inventory.rejected`, после которого заказ становится терминально `REJECTED` с причиной.

#### Scenario: Достаточный остаток

- **WHEN** доступного количества каждого ингредиента достаточно
- **THEN** `reserved` увеличивается на требуемые количества, `onHand` не меняется и публикуется один полный `inventory.reserved`

#### Scenario: Out-of-stock

- **WHEN** хотя бы одного ингредиента недостаточно
- **THEN** ни один ингредиент не резервируется, заказ получает `REJECTED` и понятную причину, а компенсация не требуется

### Requirement: Inventory deadline сохраняется в БД

После оформления заказ MUST хранить абсолютный deadline ожидания ответа склада. `inventory.reserved` или `inventory.rejected` SHALL снять этот deadline; при его истечении без ответа заказ MUST стать `CANCELLED` с кодом `TIMEOUT` и детализацией стадии inventory, атомарно опубликовав `order.cancelled`.

#### Scenario: Ответ склада до deadline

- **WHEN** до истечения срока обработан `inventory.reserved` или `inventory.rejected`
- **THEN** inventory deadline очищается и таймаут этой стадии впоследствии не отменяет заказ

#### Scenario: Inventory timeout

- **WHEN** сохранённый inventory deadline истёк, а ответ склада не обработан
- **THEN** заказ становится `CANCELLED`, виден код `TIMEOUT` с детализацией inventory и публикуется `order.cancelled`

#### Scenario: Рестарт с активным inventory deadline

- **WHEN** order-service перезапущен до истечения inventory deadline и ответ склада так и не обработан
- **THEN** после рестарта используется прежний сохранённый срок, без отсчёта заново и без потери отмены

### Requirement: Barista deadline сохраняется в БД

После подтверждения резерва заказ MUST хранить абсолютный deadline ожидания результата бариста. Начало приготовления MUST NOT продлевать или очищать его; успех либо ошибка SHALL очистить оба deadline. Истечение MUST дать `CANCELLED`/`TIMEOUT` с детализацией barista и `order.cancelled`.

#### Scenario: Ожидание продолжается после начала

- **WHEN** бариста начал приготовление, но ещё не завершил его
- **THEN** исходный barista deadline остаётся активным и его длительность определяется временем до результата, а не автоматической задержкой

#### Scenario: Barista timeout

- **WHEN** сохранённый barista deadline истёк без `barista.drink-prepared` или `barista.drink-failed`
- **THEN** заказ становится `CANCELLED` с `TIMEOUT`/barista и публикуется `order.cancelled` для компенсаций

#### Scenario: Рестарт с активным barista deadline

- **WHEN** order-service перезапущен, пока тикет ожидает результата, и результат не обработан до срока
- **THEN** после рестарта срабатывает исходный barista deadline, а не новый полный интервал

### Requirement: Обработка timeout идемпотентна

Перед timeout-отменой система SHALL повторно проверить активный статус и просроченный deadline под блокировкой заказа. Одна стадия MUST создать не более одного перехода в `CANCELLED` и одного `order.cancelled`; одновременный ответ, уже снявший deadline, отменяет срабатывание.

#### Scenario: Ответ выиграл гонку у scheduler

- **WHEN** ответ сервиса снял deadline до фиксации timeout-отмены
- **THEN** обработчик timeout не меняет новый статус и не публикует `order.cancelled`

#### Scenario: Повторная обработка просроченного заказа

- **WHEN** несколько запусков обрабатывают один уже отменённый по timeout заказ
- **THEN** терминальное состояние и причина сохраняются, а дополнительные события отмены не публикуются

### Requirement: Отмена гостем разрешена вплоть до готовности напитка

Гость SHALL иметь возможность отменить заказ в `PLACED`, `CONFIRMED` или `PREPARING` с публикацией `order.cancelled`. После обработки `barista.drink-prepared`, в `READY`, `REJECTED` и `CANCELLED`, отмена MUST быть отклонена; клиентская и системная отмены используют общую компенсацию.

#### Scenario: Отмена до начала

- **WHEN** гость отменяет заказ в `PLACED` или `CONFIRMED`
- **THEN** заказ становится `CANCELLED` с `GUEST_REQUEST`, а активный тикет и резерв компенсируются после `order.cancelled`

#### Scenario: Отмена во время приготовления

- **WHEN** гость отменяет заказ в `PREPARING` до обработки `barista.drink-prepared`
- **THEN** заказ становится `CANCELLED` с `GUEST_REQUEST`, активный тикет закрывается и ещё не списанный резерв освобождается через тот же `order.cancelled`, что используется для timeout/failure

#### Scenario: Отмена после готовности

- **WHEN** гость запрашивает отмену после `barista.drink-prepared`, в `READY` или другом терминальном статусе
- **THEN** запрос отклоняется, статус заказа не меняется и `order.cancelled` не публикуется

### Requirement: Терминальный заказ не воскрешается

Обработчики ответов inventory и barista MUST игнорировать события для терминального заказа без изменения статуса, причины и deadlines и без новых исходящих событий. Победитель гонки SHALL определяться порядком фиксации изменений в order-service, а не сравнением часов разных сервисов.

#### Scenario: Поздний reserved после timeout

- **WHEN** `inventory.reserved` приходит после фиксации `CANCELLED`
- **THEN** заказ остаётся `CANCELLED` с прежней причиной, barista deadline не создаётся

#### Scenario: Поздний prepared после отмены

- **WHEN** `barista.drink-prepared` приходит после фиксации `CANCELLED`
- **THEN** заказ не становится `READY` и новая отмена не публикуется

#### Scenario: Поздняя ошибка после READY

- **WHEN** `barista.drink-failed` приходит после фиксации `READY`
- **THEN** заказ остаётся `READY`, а `order.cancelled` не публикуется

### Requirement: Ранний ответ бариста не теряется

Если ответ бариста опережает `inventory.reserved` в order-service, он SHALL считаться доказательством состоявшегося резерва. Система MUST свернуть не наблюдавшиеся промежуточные переходы: started → `PREPARING`, prepared → `READY`, failed → `CANCELLED`; barista deadline при started должен быть активен.

#### Scenario: Prepared раньше reserved

- **WHEN** заказ `PLACED` получает `barista.drink-prepared` до `inventory.reserved`
- **THEN** заказ становится `READY`, оба deadline очищаются, а поздний `inventory.reserved` не меняет статус

#### Scenario: Started раньше reserved

- **WHEN** заказ `PLACED` получает `barista.drink-started` до `inventory.reserved`
- **THEN** заказ становится `PREPARING`, inventory deadline снимается и запускается barista deadline

#### Scenario: Failed раньше reserved

- **WHEN** заказ `PLACED` получает `barista.drink-failed` до `inventory.reserved`
- **THEN** заказ становится `CANCELLED` с `PREPARATION_FAILED` и публикуется одна компенсирующая отмена

### Requirement: Поздний order.placed не создаёт резерв после терминального решения

Склад SHALL атомарно сохранять `REJECTED` с `inventory.rejected` и `CANCELLED` с обработкой `order.cancelled`. Последующий `order.placed` с тем же `orderId` MUST быть проигнорирован при любом решении, без изменения остатков и нового inventory-ответа.

#### Scenario: Cancelled раньше placed

- **WHEN** склад сначала обработал `order.cancelled`, а затем `order.placed` того же заказа
- **THEN** решение `CANCELLED` сохранено, резерв не создан и новый ответ заказу не опубликован

#### Scenario: Повтор placed после компенсации

- **WHEN** после освобождения резерва повторно доставлен `order.placed`
- **THEN** повторное резервирование не выполняется и остатки не изменяются

#### Scenario: Повтор placed после rejection и replenish

- **WHEN** первичная нехватка зафиксировала `REJECTED` и опубликовала `inventory.rejected`, затем склад пополнен и тот же placed доставлен с новым messageId
- **THEN** новый резерв и тикет не создаются, повторный inventory-ответ не публикуется, а терминальный заказ остаётся `REJECTED`

### Requirement: Поздний inventory.reserved не создаёт активный тикет после отмены

Бариста SHALL сохранять тикет `CANCELLED`, если `order.cancelled` пришёл до создания тикета. Поздний `inventory.reserved` MUST быть проигнорирован; для существующего активного тикета отмена переводит его в `CANCELLED`, а `PREPARED` и `FAILED` остаются неизменными.

#### Scenario: Cancelled раньше reserved

- **WHEN** бариста сначала получил `order.cancelled`, затем `inventory.reserved`
- **THEN** существует только терминальный `CANCELLED`-тикет, ручные действия недоступны и события бариста не публикуются

#### Scenario: Компенсация активного тикета

- **WHEN** `order.cancelled` обработан для тикета `QUEUED` или `PREPARING`
- **THEN** тикет становится `CANCELLED` с причиной, а повторная отмена не меняет его и не создаёт событий

#### Scenario: Сериализация создания и отмены тикета

- **WHEN** `inventory.reserved` и `order.cancelled` одного orderId обрабатываются в поддерживаемой demo-конфигурации с Kafka key=orderId, одним consumer thread и одной репликой
- **THEN** создание и отмена выполняются последовательно с проверкой итогового тикета; корректность не зависит от retry после unique violation

### Requirement: Приготовление списывает резерв без возврата в stock

По `barista.drink-prepared` склад SHALL атомарно перевести все активные резервы заказа в `CONSUMED`, уменьшив и `onHand`, и `reserved`. После этого `order.cancelled` MUST NOT вернуть ингредиенты в `onHand` или изменить `CONSUMED`.

#### Scenario: Списание после успеха

- **WHEN** для заказа с резервами `RESERVED` обработан `barista.drink-prepared`
- **THEN** каждый резерв становится `CONSUMED`, а физический и зарезервированный остатки уменьшаются ровно на его количество

#### Scenario: Отмена после списания

- **WHEN** после `CONSUMED` обработан `order.cancelled`
- **THEN** списанные резервы и остатки не меняются, событие `inventory.released` для них не публикуется

### Requirement: Компенсация и списание исключают двойное применение

Склад SHALL изменять только резервы `RESERVED` и сериализовать конкурирующие release/consume по заказу. Повторные события MUST оставлять каждый резерв максимум в одном исходе `RELEASED` или `CONSUMED`; `inventory.released` публикуется только при фактическом освобождении.

#### Scenario: Повторная отмена

- **WHEN** `order.cancelled` доставлен повторно после `RELEASED`
- **THEN** `onHand`, `reserved` и статусы не меняются, второй `inventory.released` не публикуется

#### Scenario: Prepared и cancelled конкурируют

- **WHEN** для одних резервов обрабатываются `barista.drink-prepared` и `order.cancelled` в любом порядке
- **THEN** каждый резерв завершает ровно одним переходом из `RESERVED`, без одновременного списания и освобождения и без остатка `RESERVED` после обработки обоих событий

### Requirement: Коррекция склада сохраняет инварианты

Пополнение SHALL принимать только положительное количество, а коррекция `onHand` — только неотрицательное значение не ниже текущего `reserved`. Обе операции MUST использовать ту же блокировку stock row и порядок locks, что reserve/release/consume, не управлять резервами напрямую и не публиковать события саги.

#### Scenario: Пополнение для демонстрации

- **WHEN** пользователь склада пополняет ингредиент на положительное количество
- **THEN** `onHand` и доступный остаток увеличиваются, существующие резервы не меняются

#### Scenario: Некорректная коррекция

- **WHEN** пользователь задаёт отрицательный `onHand` или значение ниже `reserved`
- **THEN** операция отклоняется без изменения остатков и событий

#### Scenario: Коррекция параллельна событию саги

- **WHEN** replenish/correction и reserve/release/consume изменяют один ингредиент конкурентно
- **THEN** операции сериализуются через одинаковый `findForUpdate`/порядок locks, итоговый stock не теряет изменение и не расходится с reservations

### Requirement: Хореография остаётся transport-neutral

Взаимодействие SHALL использовать существующие доменные события, outbox и inbox без оркестратора и центрального состояния саги. Бизнес-код кофейни MUST NOT зависеть от Kafka-типов; все события имеют явный `eventType`, а `orderId` служит идентификатором агрегата и ключом партиции.

#### Scenario: События нового ручного сценария

- **WHEN** публикуются `barista.drink-started` и `order.cancelled` с `TIMEOUT`
- **THEN** они проходят через те же TxBox-контракты и общий Kafka-топик без специального Saga-транспорта или Saga Engine
