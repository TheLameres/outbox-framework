package io.txbox.producer.starter.config;

import io.txbox.producer.api.OutboxPublisher;
import io.txbox.producer.api.OutboxStore;
import io.txbox.producer.jpa.repository.OutboxJpaRepository;
import io.txbox.producer.starter.health.OutboxHealthIndicator;
import io.txbox.producer.starter.maintenance.OutboxMaintenance;
import io.txbox.producer.starter.metrics.OutboxMetrics;
import io.txbox.producer.starter.polling.OutboxPoller;
import io.txbox.producer.starter.template.OutboxTemplate;
import jakarta.persistence.EntityManagerFactory;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.config.BeanFactoryPostProcessor;
import org.springframework.boot.autoconfigure.AutoConfigurations;
import org.springframework.boot.autoconfigure.context.ConfigurationPropertiesAutoConfiguration;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.scheduling.TaskScheduler;
import org.springframework.util.ClassUtils;
import tools.jackson.databind.ObjectMapper;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.RETURNS_DEEP_STUBS;
import static org.mockito.Mockito.mock;

class OutboxAutoConfigurationTest {

    private final ApplicationContextRunner runner = new ApplicationContextRunner()
            .withConfiguration(AutoConfigurations.of(
                    ConfigurationPropertiesAutoConfiguration.class,
                    OutboxEntityAutoConfiguration.class,
                    OutboxAutoConfiguration.class))
            // После repository scanning, но до создания настоящего repository.
            .withBean(BeanFactoryPostProcessor.class, () -> beanFactory ->
                    beanFactory.registerSingleton("outboxJpaRepository", mock(OutboxJpaRepository.class)))
            .withBean(EntityManagerFactory.class,
                    () -> mock(EntityManagerFactory.class, RETURNS_DEEP_STUBS))
            .withBean(ObjectMapper.class, () -> mock(ObjectMapper.class))
            .withBean(TaskScheduler.class, () -> mock(TaskScheduler.class))
            .withBean(OutboxPublisher.class, () -> mock(OutboxPublisher.class))
            .withPropertyValues("txbox.producer.enabled=false");

    @Test
    void registersCommonBeansWithCustomPublisherWithoutKafka() {
        runner.run(context -> {
            assertThat(context).hasSingleBean(OutboxStore.class);
            assertThat(context).hasSingleBean(OutboxTemplate.class);
            assertThat(context).hasSingleBean(OutboxPoller.class);
            assertThat(context).hasSingleBean(OutboxMaintenance.class);
            assertThat(context).hasSingleBean(OutboxHealthIndicator.class);
            assertThat(context).hasSingleBean(OutboxMetrics.class);
            assertThat(context).hasSingleBean(OutboxPublisher.class);
            assertThat(context).doesNotHaveBean("outboxDestinationResolver");
            assertThat(context).doesNotHaveBean("kafkaOutboxPublisher");
            assertThat(ClassUtils.isPresent(
                    "org.springframework.kafka.core.KafkaTemplate", context.getClassLoader())).isFalse();
        });
    }
}
