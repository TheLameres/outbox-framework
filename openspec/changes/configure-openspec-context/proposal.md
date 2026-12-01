# Proposal

## Why

OpenSpec уже инициализирован в проекте, но `openspec/config.yaml` содержит только закомментированный
шаблон: секции `context` и `rules` не заполнены. В результате openspec-скиллы (propose / apply / archive)
не получают проектных ограничений автоматически и могут генерировать артефакты и код, нарушающие
инварианты TxBox (например, повесить `@Transactional` на `@InboxEventHandler` или слить транзакции
`OutboxPoller`). Нужно один раз зафиксировать контекст и правила в конфиге, чтобы они подхватывались
каждым прогоном workflow.

## What Changes

- В `openspec/config.yaml` добавляется секция `context` (строка): указатели на `README.md` (единый
  источник правды) и `AGENTS.md` (инварианты для агентов), плюс краткая выжимка ключевых инвариантов:
  - методы `@InboxEventHandler` не помечать `@Transactional` (транзакцию открывает `InboxKafkaListener`,
    иначе CGLIB-прокси лишает диспетчер аннотаций обработчиков);
  - `OutboxPoller` — три отдельные транзакции (claim / publish вне транзакции / applyOutcomes),
    это осознанное решение, не объединять;
  - `@DomainEvent` всегда с явным `eventType` — уникальным в общем топике;
  - ключ партиции Kafka = `aggregateId` — сохраняет порядок событий одного агрегата;
  - сборка — Maven multi-module реактор; интеграционные тесты требуют Docker (Testcontainers).
- В `openspec/config.yaml` добавляется секция `rules` (минимальный набор, без перегиба):
  - все артефакты писать на русском языке;
  - в proposal явно указывать, что вне скоупа change;
  - tasks дробить на маленькие проверяемые шаги.
- Никакие другие файлы проекта не изменяются; код не трогается.

## Capabilities

### New Capabilities

- `openspec-configuration`: конфигурация OpenSpec под проект — `openspec/config.yaml` предоставляет
  секции `context` и `rules`, которые openspec-скиллы применяют при генерации артефактов change.

### Modified Capabilities

(пусто — существующих спеков в проекте нет)

## Impact

- Затронут только один файл: `openspec/config.yaml` (добавление секций `context` и `rules`).
- Код, тесты, README и AGENTS.md не изменяются.
- Эффект: последующие вызовы `openspec instructions` будут подмешивать `context` и `rules`
  в генерацию артефактов; `openspec validate` должен проходить с обновлённым конфигом.

## Out of Scope

- Создание основных спеков (`openspec/specs/`) под существующие возможности фреймворка.
- Настройка секции `operations` (guidance для apply/archive) — не требуется в этом change.
- Любые изменения кода проекта и документации вне `openspec/config.yaml`.
