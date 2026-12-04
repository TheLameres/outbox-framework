package io.coffeeshop.order.config;

import java.time.Duration;
import org.springframework.boot.context.properties.ConfigurationProperties;

@ConfigurationProperties("coffeeshop.saga")
public record SagaProperties(
        Duration inventoryTimeout,
        Duration baristaTimeout,
        Duration timeoutCheckInterval) {
}
