package io.txbox.payment.service;

import org.springframework.context.annotation.Configuration;
import org.springframework.data.jpa.repository.config.EnableJpaAuditing;

/** Отдельный от @SpringBootApplication класс: срез-тесты (@WebMvcTest) не поднимают JPA-инфраструктуру. */
@Configuration(proxyBeanMethods = false)
@EnableJpaAuditing
public class JpaAuditingConfiguration {
}
