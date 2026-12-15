package io.txbox.payment.provider;

import com.somecompany.payment.event.PaymentEvents;
import io.txbox.consumer.jpa.repository.InboxJpaRepository;
import io.txbox.core.model.MessageStatus;
import io.txbox.core.model.OutboxMessage;
import io.txbox.kafka.converter.OutboxMessageKafkaConverter;
import io.txbox.payment.provider.domain.ProviderPaymentStatus;
import io.txbox.payment.provider.repository.ProviderPaymentRepository;
import io.txbox.producer.jpa.entity.OutboxEventEntity;
import io.txbox.producer.jpa.repository.OutboxJpaRepository;
import java.math.BigDecimal;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.test.web.servlet.MockMvc;
import org.testcontainers.kafka.KafkaContainer;
import org.testcontainers.postgresql.PostgreSQLContainer;
import org.testcontainers.utility.DockerImageName;
import tools.jackson.databind.ObjectMapper;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Интеграционная проверка provider-simulator на реальных PostgreSQL 17 и Kafka.
 *
 * <p>Запуск (нужен Docker):
 * <pre>{@code
 * mvn -pl txbox-examples/txbox-payment-example/txbox-payment-provider-simulator -am test
 * }</pre>
 */
@SpringBootTest(
        classes = ProviderSimulatorApplication.class,
        properties = {
                "spring.kafka.consumer.auto-offset-reset=earliest",
                "txbox.consumer.kafka.group-id=provider-simulator-test-${random.uuid}",
                "txbox.consumer.kafka.poll-timeout-ms=1000"
        }
)
@AutoConfigureMockMvc
@Import(ProviderSimulatorIntegrationTest.TestContainersConfiguration.class)
class ProviderSimulatorIntegrationTest {

    private static final String TOPIC = "payment.events";

    @Autowired
    KafkaTemplate<String, String> kafkaTemplate;
    @Autowired
    ObjectMapper objectMapper;
    @Autowired
    MockMvc mockMvc;
    @Autowired
    ProviderPaymentRepository paymentRepository;
    @Autowired
    OutboxJpaRepository outboxRepository;
    @Autowired
    InboxJpaRepository inboxRepository;

    @Test
    @DisplayName("Повтор payment.execution-requested с новым messageId не создаёт вторую операцию и второй accepted")
    void duplicateCommand_createsSingleOperationAndAccepted() throws Exception {
        var paymentId = UUID.randomUUID();

        sendCommand(paymentId);
        awaitProcessed(paymentId);
        var providerPaymentId = paymentRepository.findByPaymentId(paymentId).orElseThrow().getProviderPaymentId();

        var duplicateMessageId = sendCommand(paymentId);
        await().atMost(Duration.ofSeconds(15)).untilAsserted(() -> {
            var stored = inboxRepository.findById(duplicateMessageId);
            assertThat(stored).isPresent();
            assertThat(stored.get().getStatus()).isEqualTo(MessageStatus.PROCESSED);
        });

        var providerPayment = paymentRepository.findByPaymentId(paymentId).orElseThrow();
        assertThat(providerPayment.getProviderPaymentId()).isEqualTo(providerPaymentId);
        assertThat(providerPayment.getStatus()).isEqualTo(ProviderPaymentStatus.ACCEPTED);
        assertThat(outboxEvents(paymentId, "provider.payment-accepted"))
                .singleElement()
                .satisfies(e -> assertThat(e.getAggregateId()).isEqualTo(paymentId.toString()));
    }

    @Test
    @DisplayName("Ручной succeed: повтор — no-op, противоположный reject — 409 без события")
    void manualSucceed_repeatedIsNoOp_oppositeRejectIsConflict() throws Exception {
        var paymentId = UUID.randomUUID();
        sendCommand(paymentId);
        awaitProcessed(paymentId);

        mockMvc.perform(post("/api/provider/payments/{id}/succeed", paymentId))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("SUCCEEDED"))
                .andExpect(jsonPath("$.amount").value(100.00));

        mockMvc.perform(post("/api/provider/payments/{id}/succeed", paymentId))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("SUCCEEDED"));

        mockMvc.perform(post("/api/provider/payments/{id}/reject", paymentId)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"reason\":\"late opposite decision\"}"))
                .andExpect(status().isConflict());

        assertThat(outboxEvents(paymentId, "provider.payment-succeeded")).hasSize(1);
        assertThat(outboxEvents(paymentId, "provider.payment-rejected")).isEmpty();
    }

    @Test
    @DisplayName("Ручной reject: повтор — no-op, противоположный succeed — 409, пустая причина — 400")
    void manualReject_repeatedIsNoOp_oppositeSucceedIsConflict() throws Exception {
        var paymentId = UUID.randomUUID();
        sendCommand(paymentId);
        awaitProcessed(paymentId);

        mockMvc.perform(post("/api/provider/payments/{id}/reject", paymentId)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"reason\":\"declined by issuer\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("REJECTED"))
                .andExpect(jsonPath("$.rejectionReason").value("declined by issuer"));

        mockMvc.perform(post("/api/provider/payments/{id}/reject", paymentId)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"reason\":\"declined by issuer\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("REJECTED"));

        mockMvc.perform(post("/api/provider/payments/{id}/succeed", paymentId))
                .andExpect(status().isConflict());

        mockMvc.perform(post("/api/provider/payments/{id}/reject", paymentId)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"reason\":\" \"}"))
                .andExpect(status().isBadRequest());

        mockMvc.perform(post("/api/provider/payments/{id}/succeed", UUID.randomUUID()))
                .andExpect(status().isNotFound());

        assertThat(outboxEvents(paymentId, "provider.payment-rejected")).hasSize(1);
        assertThat(outboxEvents(paymentId, "provider.payment-succeeded")).isEmpty();
    }

    @Test
    @DisplayName("Выписка содержит стабильные ключи, сумму, валюту, статус и processedAt")
    void currentStatement_exposesReconciliationContract() throws Exception {
        var paymentId = UUID.randomUUID();
        sendCommand(paymentId);
        awaitProcessed(paymentId);
        var providerPaymentId = paymentRepository.findByPaymentId(paymentId).orElseThrow().getProviderPaymentId();

        mockMvc.perform(get("/api/provider/statements/current"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.statementId").isNotEmpty())
                .andExpect(jsonPath("$.lines[?(@.paymentId == '%s')].paymentId".formatted(paymentId))
                        .value(paymentId.toString()))
                .andExpect(jsonPath("$.lines[?(@.paymentId == '%s')].providerPaymentId".formatted(paymentId))
                        .value(providerPaymentId.toString()))
                .andExpect(jsonPath("$.lines[?(@.paymentId == '%s')].amount".formatted(paymentId))
                        .value(100.00))
                .andExpect(jsonPath("$.lines[?(@.paymentId == '%s')].currency".formatted(paymentId))
                        .value("RUB"))
                .andExpect(jsonPath("$.lines[?(@.paymentId == '%s')].status".formatted(paymentId))
                        .value("ACCEPTED"))
                .andExpect(jsonPath("$.lines[?(@.paymentId == '%s')].processedAt".formatted(paymentId))
                        .isNotEmpty());
    }

    private UUID sendCommand(UUID paymentId) throws Exception {
        var messageId = UUID.randomUUID();
        var event = new PaymentEvents.ExecutionRequested(
                paymentId, new BigDecimal("100.00"), "RUB", Instant.now());
        var message = new OutboxMessage(
                messageId,
                PaymentEvents.AGGREGATE_TYPE,
                paymentId.toString(),
                "payment.execution-requested",
                objectMapper.writeValueAsString(event),
                null,
                Instant.now(),
                0);
        kafkaTemplate.send(OutboxMessageKafkaConverter.toProducerRecord(message, TOPIC))
                .get(10, TimeUnit.SECONDS);
        return messageId;
    }

    private void awaitProcessed(UUID paymentId) {
        await().atMost(Duration.ofSeconds(20)).untilAsserted(() ->
                assertThat(paymentRepository.findByPaymentId(paymentId))
                        .get()
                        .extracting(p -> p.getStatus())
                        .isEqualTo(ProviderPaymentStatus.ACCEPTED));
    }

    private List<OutboxEventEntity> outboxEvents(UUID paymentId, String eventType) {
        return outboxRepository.findAll().stream()
                .filter(e -> paymentId.toString().equals(e.getAggregateId()))
                .filter(e -> eventType.equals(e.getEventType()))
                .toList();
    }

    @TestConfiguration(proxyBeanMethods = false)
    static class TestContainersConfiguration {

        @Bean
        @ServiceConnection
        PostgreSQLContainer postgreSQLContainer() {
            return new PostgreSQLContainer(DockerImageName.parse("postgres:17.6"))
                    .withDatabaseName("payment_provider")
                    .withUsername("payment")
                    .withPassword("payment");
        }

        @Bean
        @ServiceConnection
        KafkaContainer kafkaContainer() {
            return new KafkaContainer(DockerImageName.parse("apache/kafka:3.9.1"));
        }
    }
}
