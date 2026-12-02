package io.txbox.consumer.rabbitmq.starter.config;

import io.txbox.jpa.TxBoxJpaPackagesCustomizer;
import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.data.jpa.repository.config.EnableJpaRepositories;

import java.util.List;

/**
 * JPA-часть RabbitMQ consumer-стартер: репозитории и пакеты сущностей inbox.
 * Вынесена из {@link RabbitMqInboxAutoConfiguration}, чтобы основная
 * автоконфигурация собиралась в ApplicationContextRunner-тестах без БД.
 */
@AutoConfiguration
@EnableJpaRepositories(basePackages = {"io.txbox.consumer.jpa.repository"})
public class RabbitMqInboxJpaAutoConfiguration {

    @Bean
    public TxBoxJpaPackagesCustomizer rabbitMqInboxJpaPackagesCustomizer() {
        return () -> List.of("io.txbox.consumer.jpa.entity");
    }
}
