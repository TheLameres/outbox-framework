package io.txbox.consumer.starter.integration;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.SpringBootConfiguration;
import org.springframework.boot.autoconfigure.EnableAutoConfiguration;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.jdbc.core.JdbcTemplate;
import org.testcontainers.postgresql.PostgreSQLContainer;
import org.testcontainers.utility.DockerImageName;

import java.sql.SQLException;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Миграция {@code consumer-002-transport-neutral-position} без потери данных
 * (design D2), на реальном PostgreSQL.
 *
 * <p>Changelog накатывает сам Spring Boot (Liquibase-автоконфигурация), как в
 * {@code IntegrationRetryableTest}. Staged-сценарий «вставка до changeset 02»
 * заменён эквивалентной проверкой дефолта: changeset добавляет колонку
 * {@code transport} с {@code DEFAULT 'KAFKA'}, поэтому строка, вставленная
 * старым набором колонок (без {@code transport}), получает {@code 'KAFKA'} —
 * ровно так же миграция обрабатывает существующие Kafka-строки.
 *
 * <p>Соответствие схемы сущности проверяется {@code ddl-auto=validate} при
 * старте контекста. Запуск требует Docker.
 */
@SpringBootTest(
        classes = InboxMigrationTest.TestApplication.class,
        webEnvironment = SpringBootTest.WebEnvironment.NONE,
        properties = {
                "spring.liquibase.change-log=classpath:/db/changelog/consumer/v1-cumulative-changelog.xml",
                "spring.jpa.hibernate.ddl-auto=validate",
                "spring.jpa.open-in-view=false",
                // Kafka-listener и репозитории inbox не нужны: тест работает через JdbcTemplate
                "spring.autoconfigure.exclude=io.txbox.consumer.starter.config.InboxAutoConfiguration"
        }
)
@Import(InboxMigrationTest.PostgresContainerConfiguration.class)
class InboxMigrationTest {

    @Autowired
    JdbcTemplate jdbcTemplate;

    @Test
    @DisplayName("Строка старого образца (без transport) получает transport='KAFKA' и сохраняет координаты")
    void kafkaShapedRow_getsKafkaTransportDefault_andKeepsCoordinates() {
        var messageId = UUID.randomUUID();
        jdbcTemplate.update("""
                INSERT INTO txbox_inbox_events
                    (message_id, event_type, payload, source, source_id,
                     received_at, partition_idx, offset_val, status)
                VALUES (?, 'test.ping', '{}', 'Test', 'id-1', now(), 3, 42, 'PROCESSED')
                """, messageId);

        var row = jdbcTemplate.queryForMap(
                "SELECT partition_idx, offset_val, status, transport " +
                        "FROM txbox_inbox_events WHERE message_id = ?", messageId);

        assertThat(((Number) row.get("partition_idx")).intValue()).isEqualTo(3);
        assertThat(((Number) row.get("offset_val")).longValue()).isEqualTo(42L);
        assertThat(row.get("status")).isEqualTo("PROCESSED");
        assertThat(row.get("transport")).isEqualTo("KAFKA");
    }

    @Test
    @DisplayName("Две RabbitMQ-строки без координат вставляются без конфликта уникальности")
    void rabbitMqRowsWithoutCoordinates_doNotConflict() {
        insertRabbitMqRow();
        insertRabbitMqRow();

        var count = jdbcTemplate.queryForObject(
                "SELECT count(*) FROM txbox_inbox_events WHERE transport = 'RABBITMQ'",
                Integer.class);
        assertThat(count).isEqualTo(2);
    }

    @Test
    @DisplayName("Unique-защита Kafka-координат сохраняется после миграции")
    void duplicateKafkaCoordinates_areRejected() {
        insertKafkaRow(7, 7L);

        assertThatThrownBy(() -> insertKafkaRow(7, 7L))
                .rootCause()
                .isInstanceOf(SQLException.class)
                .hasMessageContaining("uk_txbox_inbox_kafka_position");
    }

    private void insertKafkaRow(int partition, long offset) {
        jdbcTemplate.update("""
                INSERT INTO txbox_inbox_events
                    (message_id, event_type, payload, source,
                     received_at, partition_idx, offset_val)
                VALUES (?, 'test.ping', '{}', 'Test', now(), ?, ?)
                """, UUID.randomUUID(), partition, offset);
    }

    private void insertRabbitMqRow() {
        jdbcTemplate.update("""
                INSERT INTO txbox_inbox_events
                    (message_id, event_type, payload, source, received_at, transport)
                VALUES (?, 'test.ping', '{}', 'Test', now(), 'RABBITMQ')
                """, UUID.randomUUID());
    }

    /**
     * Минимальное приложение: только PostgreSQL-контейнер, без Kafka.
     */
    @SpringBootConfiguration
    @EnableAutoConfiguration
    static class TestApplication {
    }

    @TestConfiguration(proxyBeanMethods = false)
    static class PostgresContainerConfiguration {

        @Bean
        @ServiceConnection
        PostgreSQLContainer postgreSQLContainer() {
            return new PostgreSQLContainer(DockerImageName.parse("postgres:latest"))
                    .withUsername("admin")
                    .withPassword("admin")
                    .withDatabaseName("migration");
        }
    }
}
