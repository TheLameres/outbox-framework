# Tasks

## 1. Секция context в openspec/config.yaml

- [x] 1.1 Добавить в `openspec/config.yaml` секцию `context` (строка) с указателями на `README.md`
  (единый источник правды) и `AGENTS.md` (инварианты для агентов); проверить, что файл остаётся
  валидным YAML.
- [x] 1.2 Включить в `context` краткую выжимку инвариантов: методы `@InboxEventHandler` без
  `@Transactional`; `OutboxPoller` — три отдельные транзакции (claim / publish вне транзакции /
  applyOutcomes), осознанное решение; `@DomainEvent` всегда с явным `eventType`; ключ партиции Kafka =
  `aggregateId`; сборка Maven multi-module, интеграционные тесты требуют Docker (Testcontainers).
  Проверить: текст не дублирует README дословно и укладывается в лаконичный стиль шаблона.

## 2. Секция rules в openspec/config.yaml

- [x] 2.1 Добавить в `openspec/config.yaml` секцию `rules` с минимальным набором правил артефактов:
  все артефакты на русском языке; proposal указывает, что вне скоупа; tasks дробятся на проверяемые
  шаги. Проверить: стиль соответствует закомментированному примеру в шаблоне конфига.

## 3. Проверка

- [x] 3.1 Проверить, что CLI подхватывает конфиг: `openspec instructions proposal --change
  configure-openspec-context --json` возвращает в полях `context` и `rules` текст новых секций.
- [x] 3.2 Прогнать `openspec validate configure-openspec-context` — без ошибок.
- [x] 3.3 Проверить diff (`git status` / `git diff`): изменён только `openspec/config.yaml`; код,
  тесты, `README.md` и `AGENTS.md` не тронуты.
