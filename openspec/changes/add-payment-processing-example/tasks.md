# Tasks

## 1. Reactor и каркас примера

- [ ] 1.1 Создать `txbox-examples/txbox-payment-example/pom.xml` с модулями domain, payment-service и provider-simulator; зарегистрировать пример ровно один раз в `txbox-examples/pom.xml`. Проверка: путь root → examples → payment-example → приложения не содержит duplicate modules.
- [ ] 1.2 Настроить Java 25, Boot 4.1.2, Kafka producer/consumer starters, web, validation, JPA, Liquibase, PostgreSQL и Testcontainers по аналогии с существующими примерами. Проверка: бизнес-код не импортирует Kafka-типы и не меняет модули фреймворка.
- [ ] 1.3 Добавить два `@SpringBootApplication`, отдельные `application.yml`, Liquibase master changelogs, `ddl-auto=validate`, общий топик `payment.events` и пакеты сканирования событий. Проверка: сервисы используют разные JDBC URL и consumer group IDs.

## 2. Доменные контракты

- [ ] 2.1 Определить `PaymentStatus` и разрешённые переходы `CREATED/RESERVED/PROCESSING/COMPLETED/REJECTED` согласно design D2. Проверка: unit-тесты запрещают выход из терминалов и разрешают финал до accepted.
- [ ] 2.2 Определить события `payment.execution-requested`, `provider.payment-accepted`, `provider.payment-succeeded`, `provider.payment-rejected` с явными `@DomainEvent(eventType=...)`, `paymentId` и денежными полями. Проверка: eventType уникальны, timestamps имеют `Instant`, суммы — `BigDecimal`.
- [ ] 2.3 Добавить EventContractTest на JSON round-trip и DomainEventScanner. Проверка: все четыре типа находятся сканером в обоих приложениях.

## 3. Payment-service: создание и резерв

- [ ] 3.1 Создать Liquibase-схемы payment, status history, account и начальные RUB-счета с ограничениями положительных сумм и уникальным `(client_id, idempotency_key)`. Проверка: JPA mapping проходит validate, request hash и причина отказа сохраняются.
- [ ] 3.2 Реализовать идемпотентный `INSERT ON CONFLICT DO NOTHING`, блокировку платежа и проверку request hash. Проверка: параллельные одинаковые запросы возвращают один paymentId; другой payload с тем же ключом даёт 409.
- [ ] 3.3 Реализовать атомарный reserve одним условным UPDATE. Проверка: при остатке 100 два конкурентных платежа по 100 дают только один `RESERVED`, доступный остаток не отрицателен.
- [ ] 3.4 Сохранять history и `payment.execution-requested` через `OutboxTemplate` в той же TX; при insufficient funds сохранять `REJECTED` без команды провайдеру. Проверка: rollback не оставляет частичный резерв или платёж без исхода.

## 4. Provider-simulator

- [ ] 4.1 Создать `provider_payment` с уникальным `paymentId`, `providerPaymentId`, суммой, валютой и `ACCEPTED/SUCCEEDED/REJECTED`. Проверка: Liquibase и JPA согласованы.
- [ ] 4.2 Добавить inbox handler команды без `@Transactional`: первичная команда создаёт ACCEPTED и accepted event, бизнес-повтор — no-op. Проверка: новый messageId с тем же paymentId не создаёт вторую запись и второе accepted.
- [ ] 4.3 Реализовать ручные succeed/reject под row lock с атомарной outbox-публикацией и ProblemDetail 409 для противоположного терминала. Проверка: повтор того же результата не создаёт событие, итоговая сумма не меняется.

## 5. Payment-service: обработка ответов и ledger

- [ ] 5.1 Добавить ledger transaction/entries и reconciliation-ready поля платежа; обеспечить уникальный `ledger_transaction.payment_id` и проверку debit=credit. Проверка: нельзя сохранить несбалансированную операцию через LedgerService.
- [ ] 5.2 Реализовать accepted handler без `@Transactional`: lock платежа, `RESERVED → PROCESSING`, повтор и поздний accepted — no-op. Проверка: терминальный платёж и его history не перезаписываются.
- [ ] 5.3 Реализовать succeeded через стандартный settlement-метод: проверка денег, списание posted/reserved, clearing, две проводки, COMPLETED и history в одной TX. Проверка: повтор с новым messageId не создаёт проводки и не меняет остатки.
- [ ] 5.4 Реализовать rejected через тот же lock: только снятие активного резерва и `REJECTED`. Проверка: повторный reject не увеличивает доступный остаток; после COMPLETED конфликт не меняет деньги.
- [ ] 5.5 Проверить финальное событие до accepted и отсутствие автоотказа по времени ожидания. Проверка: `RESERVED → COMPLETED/REJECTED` допускается, активный платёж без ответа остаётся для сверки.

## 6. Сверка

- [ ] 6.1 Добавить provider statement endpoint и payment-service HTTP client с вызовом вне транзакции сохранения результата. Проверка: statement содержит стабильные бизнес-ключи, сумму, валюту и внешний статус.
- [ ] 6.2 Создать таблицы reconciliation run/raw lines/breaks, уникальность строк выписки и сохранение исходных значений до исправлений. Проверка: повторный импорт той же строки не создаёт дубликат.
- [ ] 6.3 Реализовать matching по paymentId/providerPaymentId, grace period и классификацию `MATCHED/MISSING_INTERNAL/MISSING_EXTERNAL/AMOUNT_MISMATCH/STATUS_MISMATCH/DUPLICATE`. Проверка: недавний активный платёж не считается MISSING_EXTERNAL.
- [ ] 6.4 Добавить безопасное восстановление accepted/succeeded/rejected только через методы из §5 и только при совпадении денег. Проверка: потерянный succeeded завершает платёж один раз; конфликт терминалов и MISSING_EXTERNAL не меняют остатки автоматически.

## 7. REST, Compose и документация

- [ ] 7.1 Добавить REST API payment/provider/reconciliation из design D8, Bean Validation и единый ProblemDetail для 400/404/409. Проверка: API не предоставляет прямых операций «изменить статус», «сделать проводку» или «снять резерв».
- [ ] 7.2 Добавить Docker Compose: Kafka KRaft, PostgreSQL 17 с двумя базами, payment-service на 8084 и provider-simulator на 8085. Проверка: `docker compose config -q` проходит, приложения не делят JPA-схемы.
- [ ] 7.3 Написать README примера с созданием счёта/начальных данных, curl happy path, reject, insufficient funds, повторным Idempotency-Key, ручным повтором provider action и сверкой. Проверка: каждый сценарий содержит ожидаемые статусы и остатки.
- [ ] 7.4 Обновить корневые README/AGENTS только картой нового примера и командами запуска; явно перечислить ограничения RUB-only, Kafka-only, отсутствие reversal и production security. Проверка: существующие описания full/coffeeshop не изменены по смыслу.

## 8. Objective verification

- [ ] 8.1 Выполнить `mvn -pl txbox-examples/txbox-payment-example/txbox-payment-domain -am test`. Ожидание: доменные и event-contract tests PASS.
- [ ] 8.2 Выполнить `mvn -pl txbox-examples/txbox-payment-example/txbox-payment-service -am test` с Docker. Ожидание: идемпотентность, конкуренция, ledger и reconciliation tests PASS на PostgreSQL/Kafka Testcontainers.
- [ ] 8.3 Выполнить `mvn -pl txbox-examples/txbox-payment-example/txbox-payment-provider-simulator -am test` с Docker. Ожидание: бизнес-дедупликация и ручные терминальные переходы PASS.
- [ ] 8.4 Выполнить полный `mvn clean install`. Ожидание: новый пример и все существующие модули собираются, прежние тесты не сломаны.
- [ ] 8.5 Запустить Compose и провести ручной сквозной сценарий: успех, отказ, повтор API, повтор события, остановка ответа и восстановление через сверку. Проверка: итоговые остатки/проводки совпадают с README; невыполненные runtime-пункты не отмечать как PASS.
- [ ] 8.6 Провести статический review: нет `@Transactional` на inbox handlers, HTTP внутри ledger TX, `double`, прямого Kafka в бизнес-коде, изменений `OutboxPoller` и автоматического reject по тайм-ауту/MISSING_EXTERNAL.
