package io.txbox.consumer.rabbitmq.starter.integration;

import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.context.annotation.Bean;
import org.testcontainers.postgresql.PostgreSQLContainer;
import org.testcontainers.rabbitmq.RabbitMQContainer;
import org.testcontainers.utility.DockerImageName;

/**
 * Реальные PostgreSQL и RabbitMQ для интеграционных тестов.
 *
 * <p>{@code @ServiceConnection} подставляет адреса контейнеров в
 * {@code spring.datasource.*} и {@code spring.rabbitmq.*}.
 */
@TestConfiguration(proxyBeanMethods = false)
public class RabbitTestContainersConfiguration {

    @Bean
    @ServiceConnection
    public PostgreSQLContainer postgreSQLContainer() {
        return new PostgreSQLContainer(DockerImageName.parse("postgres:latest"))
                .withUsername("admin")
                .withPassword("admin")
                .withDatabaseName("example");
    }

    @Bean
    @ServiceConnection
    public RabbitMQContainer rabbitMQContainer() {
        return new RabbitMQContainer(DockerImageName.parse("rabbitmq:3.13"));
    }
}
