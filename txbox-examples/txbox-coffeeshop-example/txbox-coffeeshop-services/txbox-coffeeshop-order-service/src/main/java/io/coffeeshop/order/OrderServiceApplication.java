package io.coffeeshop.order;

import io.coffeeshop.order.config.SagaProperties;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.context.properties.EnableConfigurationProperties;

/**
 * Сервис заказов.
 *
 * <p>Владеет таблицами {@code orders} и {@code order_lines}. Обе стороны паттерна живут
 * в одном приложении: outbox пишет {@code order.placed}, inbox читает
 * {@code inventory.*} и {@code barista.*}.
 *
 * <p>Репозитории объявлены явно. Стартеры txbox тоже используют
 * {@code @EnableJpaRepositories} — со своими пакетами. Несколько таких аннотаций
 * с непересекающимися пакетами Spring Data обрабатывает штатно, зато пакет сервиса
 * сканируется независимо от порядка автоконфигураций.
 */
@SpringBootApplication
@EnableConfigurationProperties(SagaProperties.class)
public class OrderServiceApplication {

    public static void main(String[] args) {
        SpringApplication.run(OrderServiceApplication.class, args);
    }
}
