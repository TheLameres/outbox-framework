package io.txbox.payment.service.repository.conflict.impl;

import io.txbox.payment.service.repository.conflict.api.OnConflictBuilder;
import io.txbox.payment.service.repository.conflict.impl.hibernate.HibernateOnConflictExecutor;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration(proxyBeanMethods = false)
class OnConflictConfiguration {

    @Bean
    OnConflictBuilderFactory onConflictBuilderFactory() {
        return new OnConflictBuilderFactory() {
            @Override
            public <T> OnConflictBuilder<T> create(Class<T> entityType) {
                return new DefaultOnConflictBuilder<>();
            }
        };
    }

    @Bean
    HibernateOnConflictExecutor hibernateOnConflictExecutor() {
        return new HibernateOnConflictExecutor();
    }
}