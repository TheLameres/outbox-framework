package io.txbox.consumer.starter.config;

import io.txbox.consumer.dispatcher.InboxEventDispatcher;
import io.txbox.consumer.jpa.repository.InboxJpaRepository;
import io.txbox.consumer.starter.health.InboxHealthIndicator;
import io.txbox.consumer.starter.metrics.InboxMetrics;
import io.txbox.consumer.store.InboxStore;
import jakarta.persistence.EntityManagerFactory;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.config.BeanFactoryPostProcessor;
import org.springframework.boot.autoconfigure.AutoConfigurations;
import org.springframework.boot.autoconfigure.context.ConfigurationPropertiesAutoConfiguration;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.util.ClassUtils;
import tools.jackson.databind.ObjectMapper;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.RETURNS_DEEP_STUBS;
import static org.mockito.Mockito.mock;

class InboxAutoConfigurationTest {

    private final ApplicationContextRunner runner = new ApplicationContextRunner()
            .withConfiguration(AutoConfigurations.of(
                    ConfigurationPropertiesAutoConfiguration.class,
                    InboxEntityAutoConfiguration.class,
                    InboxAutoConfiguration.class))
            // После repository scanning, но до создания настоящего repository.
            .withBean(BeanFactoryPostProcessor.class, () -> beanFactory ->
                    beanFactory.registerSingleton("inboxJpaRepository", mock(InboxJpaRepository.class)))
            .withBean(EntityManagerFactory.class,
                    () -> mock(EntityManagerFactory.class, RETURNS_DEEP_STUBS))
            .withBean(ObjectMapper.class, () -> mock(ObjectMapper.class));

    @Test
    void registersCommonBeansAndBindsSharedPropertiesWithoutKafka() {
        runner.withPropertyValues("txbox.consumer.domain-event-base-packages=com.example.events")
                .run(context -> {
                    assertThat(context).hasSingleBean(InboxStore.class);
                    assertThat(context).hasSingleBean(InboxEventDispatcher.class);
                    assertThat(context).hasSingleBean(InboxHealthIndicator.class);
                    assertThat(context).hasSingleBean(InboxMetrics.class);
                    assertThat(context.getBean(InboxProperties.class).jpa().batchSize()).isEqualTo(10);
                    assertThat(context.getBean(InboxProperties.class).domainEventBasePackages())
                            .containsExactly("com.example.events");
                    assertThat(context).doesNotHaveBean("inboxListenerContainerFactory");
                    assertThat(context).doesNotHaveBean("inboxKafkaListenerRegistrar");
                    assertThat(ClassUtils.isPresent(
                            "org.springframework.kafka.core.ConsumerFactory", context.getClassLoader())).isFalse();
                });
    }
}
