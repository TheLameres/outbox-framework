package io.txbox.consumer.rabbitmq.starter.integration;

import io.txbox.consumer.jpa.repository.InboxJpaRepository;
import io.txbox.consumer.rabbitmq.starter.integration.listeners.FlakyRabbitPingListener;
import io.txbox.core.model.MessageStatus;
import io.txbox.core.model.OutboxMessage;
import io.txbox.producer.starter.template.OutboxTemplate;
import io.txbox.rabbitmq.converter.OutboxMessageRabbitConverter;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.amqp.rabbit.core.RabbitAdmin;
import org.springframework.amqp.rabbit.core.RabbitTemplate;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.SpringBootConfiguration;
import org.springframework.boot.autoconfigure.EnableAutoConfiguration;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.ComponentScan;
import org.springframework.context.annotation.Import;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Duration;
import java.time.Instant;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

/**
 * Сквозные интеграционные тесты RabbitMQ-транспорта на реальных RabbitMQ и
 * PostgreSQL (зеркало {@code IntegrationRetryableTest} Kafka-пути).
 *
 * <p>Покрывает требования спек rabbitmq-outbox / rabbitmq-inbox:
 * end-to-end publish → consume, дедуп по messageId, Retryable (redelivery,
 * исчерпание попыток → DLQ без записи в inbox), Fatal (FAILED в inbox + DLQ
 * без повторов).
 *
 * <p>Запуск — только с Docker:
 * <pre>{@code
 * mvn -pl txbox-consumer/txbox-consumer-rabbitmq-starter -am test
 * }</pre>
 */
@SpringBootTest(
        classes = RabbitMqIntegrationTest.TestApplication.class,
        webEnvironment = SpringBootTest.WebEnvironment.NONE,
        properties = {
                // Схемы outbox + inbox из Liquibase-changelog'ов стартеров,
                // а не сгенерированная Hibernate DDL.
                "spring.liquibase.change-log=classpath:/db/changelog/rabbitmq-it-changelog.xml",
                "spring.jpa.hibernate.ddl-auto=validate",
                "spring.jpa.open-in-view=false",

                // Kafka-автоконфигурация consumer-стартерa не нужна: changelog
                // берём из его jar, а listener — только RabbitMQ.
                "spring.autoconfigure.exclude="
                        + "io.txbox.consumer.starter.config.InboxAutoConfiguration,"
                        + "io.txbox.consumer.starter.config.InboxEntityAutoConfiguration",

                "txbox.consumer.rabbitmq.queue=" + RabbitMqIntegrationTest.QUEUE,
                "txbox.consumer.rabbitmq.retry.max-attempts=3",
                "txbox.consumer.rabbitmq.retry.initial-interval=100ms",
                "txbox.consumer.rabbitmq.retry.max-interval=500ms",

                "txbox.producer.rabbitmq.routing-key=" + RabbitMqIntegrationTest.QUEUE,
                "txbox.producer.polling.interval=200ms",

                "txbox.consumer.domain-event-base-packages=io.txbox.consumer.rabbitmq.starter.integration"
        }
)
@Import(RabbitTestContainersConfiguration.class)
class RabbitMqIntegrationTest {

    static final String QUEUE = "txbox-it-queue";
    static final String EXCHANGE = "txbox.events";
    static final String DLQ = QUEUE + ".dlq";

    @Autowired
    InboxJpaRepository inboxRepository;

    @Autowired
    FlakyRabbitPingListener listener;

    @Autowired
    RabbitTemplate rabbitTemplate;

    @Autowired
    RabbitAdmin rabbitAdmin;

    @Autowired
    OutboxTemplate outboxTemplate;

    @Autowired
    PlatformTransactionManager transactionManager;

    @BeforeEach
    void reset() {
        listener.reset();
        inboxRepository.deleteAll();
        rabbitAdmin.purgeQueue(QUEUE, false);
        rabbitAdmin.purgeQueue(DLQ, false);
    }

    // ── 6.1 сквозной тест publish → consume ──────────────────────────────

    @Test
    @DisplayName("Событие через OutboxTemplate доезжает до обработчика, inbox-запись PROCESSED")
    void outboxEvent_reachesHandler_andIsProcessed() {
        var aggregateId = UUID.randomUUID().toString();

        // OutboxTemplate требует транзакцию (TX#1 outbox-паттерна)
        new TransactionTemplate(transactionManager).executeWithoutResult(tx ->
                outboxTemplate.publish(
                        new TestRabbitPing(TestRabbitPing.SUCCEED_IMMEDIATELY),
                        TestRabbitPing.AGGREGATE_TYPE, aggregateId));

        await()
                .atMost(Duration.ofSeconds(30))
                .pollInterval(Duration.ofMillis(250))
                .untilAsserted(() -> {
                    var stored = inboxRepository.findAll();
                    assertThat(stored)
                            .as("событие из outbox должно попасть в inbox")
                            .hasSize(1);
                    assertThat(stored.getFirst().getStatus())
                            .isEqualTo(MessageStatus.PROCESSED);
                });
    }

    // ── 6.2 дедупликация по messageId ────────────────────────────────────

    @Test
    @DisplayName("Повторная доставка того же messageId не вызывает обработчик")
    void duplicateMessageId_isNotProcessedAgain() {
        var messageId = UUID.randomUUID();
        sendPing(messageId, TestRabbitPing.SUCCEED_IMMEDIATELY);
        sendPing(messageId, TestRabbitPing.SUCCEED_IMMEDIATELY);

        await()
                .atMost(Duration.ofSeconds(30))
                .pollInterval(Duration.ofMillis(250))
                .untilAsserted(() -> {
                    var stored = inboxRepository.findById(messageId);
                    assertThat(stored).isPresent();
                    assertThat(stored.get().getStatus()).isEqualTo(MessageStatus.PROCESSED);
                });

        // Даём время на возможную ошибочную повторную обработку дубликата
        await().pollDelay(Duration.ofSeconds(2)).until(() -> true);

        assertThat(listener.attempts(messageId))
                .as("дубликат завершённого messageId подтверждается без вызова обработчика")
                .isEqualTo(1);
    }

    // ── 6.3 Retryable ────────────────────────────────────────────────────

    @Test
    @DisplayName("Retryable: временная ошибка → повторная попытка → PROCESSED")
    void retryableOutcome_isRetriedAndProcessed() {
        var messageId = UUID.randomUUID();
        sendPing(messageId, "flaky-once");

        await()
                .atMost(Duration.ofSeconds(30))
                .pollInterval(Duration.ofMillis(250))
                .untilAsserted(() -> assertThat(listener.attempts(messageId))
                        .as("handler должен быть вызван повторно после Retryable")
                        .isGreaterThanOrEqualTo(2));

        await()
                .atMost(Duration.ofSeconds(15))
                .pollInterval(Duration.ofMillis(250))
                .untilAsserted(() -> {
                    var stored = inboxRepository.findById(messageId);
                    assertThat(stored).isPresent();
                    assertThat(stored.get().getStatus()).isEqualTo(MessageStatus.PROCESSED);
                });
    }

    @Test
    @DisplayName("Retryable: исчерпание попыток → DLQ, записи в inbox нет (TX откачена)")
    void exhaustedRetry_goesToDlq_withoutInboxRecord() {
        var messageId = UUID.randomUUID();
        sendPing(messageId, TestRabbitPing.FAIL_ALWAYS);

        await()
                .atMost(Duration.ofSeconds(30))
                .pollInterval(Duration.ofMillis(500))
                .until(() -> rabbitTemplate.receive(DLQ, 1000) != null);

        assertThat(listener.attempts(messageId))
                .as("ровно max-attempts попыток, затем reject без requeue")
                .isEqualTo(3);
        assertThat(inboxRepository.findById(messageId))
                .as("TX откачена вместе с save() — записи в inbox не остаётся")
                .isEmpty();
    }

    // ── 6.4 Fatal ────────────────────────────────────────────────────────

    @Test
    @DisplayName("Fatal: FAILED сохранён (TX закоммичена), сообщение в DLQ, повторов нет")
    void fatalOutcome_marksFailedAndGoesToDlq_withoutRetry() {
        var messageId = UUID.randomUUID();
        sendPing(messageId, TestRabbitPing.FAIL_FATALLY);

        await()
                .atMost(Duration.ofSeconds(30))
                .pollInterval(Duration.ofMillis(250))
                .untilAsserted(() -> {
                    var stored = inboxRepository.findById(messageId);
                    assertThat(stored).isPresent();
                    assertThat(stored.get().getStatus())
                            .as("отметка FAILED переживает reject (noRollbackFor)")
                            .isEqualTo(MessageStatus.FAILED);
                });

        await()
                .atMost(Duration.ofSeconds(15))
                .pollInterval(Duration.ofMillis(500))
                .until(() -> rabbitTemplate.receive(DLQ, 1000) != null);

        // Даём время на возможный ошибочный повтор
        await().pollDelay(Duration.ofSeconds(2)).until(() -> true);

        assertThat(listener.attempts(messageId))
                .as("Fatal не должен ретраиться")
                .isEqualTo(1);
    }

    // ── helpers ──────────────────────────────────────────────────────────

    /**
     * Публикует сообщение теми же средствами, что и продюсер:
     * через {@link OutboxMessageRabbitConverter}, чтобы набор заголовков
     * {@code txbox-*} совпадал с боевым.
     */
    private void sendPing(UUID messageId, String text) {
        var outboxMessage = new OutboxMessage(
                messageId,
                TestRabbitPing.AGGREGATE_TYPE,
                UUID.randomUUID().toString(),
                TestRabbitPing.EVENT_TYPE,
                "{\"text\":\"" + text + "\"}",
                null,
                Instant.now(),
                0);

        rabbitTemplate.send(EXCHANGE, QUEUE,
                OutboxMessageRabbitConverter.toAmqpMessage(outboxMessage));
    }

    /**
     * Минимальное приложение для теста: сканирование ограничено пакетом
     * слушателей, иначе в контекст попали бы тестовые конфигурации.
     */
    @SpringBootConfiguration
    @EnableAutoConfiguration
    @ComponentScan(basePackages = "io.txbox.consumer.rabbitmq.starter.integration.listeners")
    static class TestApplication {
    }
}
