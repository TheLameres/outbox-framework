# openspec-configuration Specification

## Purpose

Определяет, что конфигурация OpenSpec в проекте (`openspec/config.yaml`) предоставляет openspec-скиллам
проектный контекст и правила артефактов, чтобы генерируемые change-артефакты учитывали инварианты TxBox.

## Requirements

### Requirement: Секция context в openspec/config.yaml

`openspec/config.yaml` SHALL содержать секцию `context` (строка) с указателями на `README.md` (единый
источник правды) и `AGENTS.md` (инварианты для агентов) и краткой выжимкой ключевых инвариантов проекта,
без дословного дублирования README.

#### Scenario: Конфиг содержит context с указателями и инвариантами

- **WHEN** открыт файл `openspec/config.yaml`
- **THEN** секция `context` присутствует и содержит: указатели на `README.md` и `AGENTS.md`; инварианты
  про методы `@InboxEventHandler` без `@Transactional`, три отдельные транзакции `OutboxPoller`, явный
  `eventType` в `@DomainEvent`, ключ партиции Kafka = `aggregateId`, сборку Maven multi-module и
  требование Docker для интеграционных тестов

#### Scenario: CLI подхватывает context

- **WHEN** выполняется `openspec instructions <artifact-id> --change <name> --json`
- **THEN** поле `context` в ответе содержит текст секции `context` из `openspec/config.yaml`

### Requirement: Секция rules в openspec/config.yaml

`openspec/config.yaml` SHALL содержать секцию `rules` с минимальным набором правил для артефактов:
все артефакты на русском языке; proposal указывает, что вне скоупа; tasks дробятся на проверяемые шаги.

#### Scenario: Конфиг содержит rules

- **WHEN** открыт файл `openspec/config.yaml`
- **THEN** секция `rules` присутствует и содержит правила для артефактов: русский язык артефактов,
  явное «вне скоупа» в proposal, дробные проверяемые шаги в tasks

#### Scenario: CLI подхватывает rules

- **WHEN** выполняется `openspec instructions proposal --change <name> --json`
- **THEN** поле `rules` в ответе содержит правила из секции `rules` конфига

### Requirement: Конфиг валиден и не меняет остальные файлы

Секции `context` и `rules` MUST соответствовать стилю закомментированного шаблона конфига, и change не
MUST изменять файлы проекта вне `openspec/config.yaml`.

#### Scenario: Валидация проходит

- **WHEN** выполняется `openspec validate configure-openspec-context`
- **THEN** валидация проходит без ошибок

#### Scenario: Diff ограничен конфигом

- **WHEN** change реализован и просмотрен diff репозитория
- **THEN** изменён только `openspec/config.yaml`; код, тесты, `README.md` и `AGENTS.md` не изменены
