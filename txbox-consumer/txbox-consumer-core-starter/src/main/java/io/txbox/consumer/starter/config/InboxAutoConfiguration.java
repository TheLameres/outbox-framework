package io.txbox.consumer.starter.config;

import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import io.txbox.consumer.dispatcher.InboxEventDispatcher;
import io.txbox.consumer.jpa.repository.InboxJpaRepository;
import io.txbox.consumer.jpa.store.JpaInboxStore;
import io.txbox.consumer.starter.health.InboxHealthIndicator;
import io.txbox.consumer.starter.metrics.InboxMetrics;
import io.txbox.consumer.store.InboxStore;
import io.txbox.jpa.SharedJpaAutoConfiguration;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.boot.data.jpa.autoconfigure.DataJpaRepositoriesAutoConfiguration;
import org.springframework.boot.hibernate.autoconfigure.HibernateJpaAutoConfiguration;
import org.springframework.context.ApplicationContext;
import org.springframework.context.annotation.Bean;
import org.springframework.data.jpa.repository.config.EnableJpaRepositories;
import tools.jackson.databind.ObjectMapper;

@AutoConfiguration(after = {
        HibernateJpaAutoConfiguration.class,
        DataJpaRepositoriesAutoConfiguration.class,
        SharedJpaAutoConfiguration.class
})
@EnableConfigurationProperties(InboxProperties.class)
@EnableJpaRepositories(basePackages = {"io.txbox.consumer.jpa.repository"})
public class InboxAutoConfiguration {

    @Bean
    public InboxStore inboxStore(InboxJpaRepository repository) {
        return new JpaInboxStore(repository);
    }

    @Bean
    public InboxEventDispatcher inboxEventDispatcher(ApplicationContext context,
                                                     ObjectMapper objectMapper,
                                                     InboxProperties properties) {
        return new InboxEventDispatcher(context, objectMapper, properties);
    }

    @Bean
    public InboxHealthIndicator inboxHealthIndicator(InboxStore inboxStore) {
        return new InboxHealthIndicator(inboxStore);
    }

    @Bean
    public InboxMetrics inboxMetrics(InboxStore inboxStore,
                                     ObjectProvider<MeterRegistry> meters) {
        return new InboxMetrics(inboxStore, meters.getIfAvailable(SimpleMeterRegistry::new));
    }
}
