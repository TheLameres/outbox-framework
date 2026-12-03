package io.txbox.consumer.starter.config;

import io.txbox.consumer.dispatcher.InboxEventDispatcher;
import io.txbox.consumer.kafka.configuration.KafkaConsumerConfiguration;
import io.txbox.consumer.kafka.listener.InboxKafkaListener;
import io.txbox.consumer.starter.registrar.InboxKafkaListenerRegistrar;
import io.txbox.consumer.store.InboxStore;
import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.kafka.config.ConcurrentKafkaListenerContainerFactory;
import org.springframework.kafka.config.KafkaListenerContainerFactory;
import org.springframework.kafka.config.KafkaListenerEndpointRegistry;
import org.springframework.kafka.core.ConsumerFactory;
import org.springframework.kafka.listener.ContainerProperties;
import org.springframework.messaging.handler.annotation.support.DefaultMessageHandlerMethodFactory;

@AutoConfiguration(after = InboxAutoConfiguration.class)
@EnableConfigurationProperties(KafkaInboxProperties.class)
public class InboxKafkaAutoConfiguration {

    @Bean
    public InboxKafkaListener inboxKafkaListener(InboxStore store,
                                                 InboxEventDispatcher dispatcher) {
        return new InboxKafkaListener(store, dispatcher);
    }

    /**
     * Kafka listener container factory — настраивает transactional semantics
     * и manual offset management для inbox.
     */
    @Bean(name = "inboxListenerContainerFactory")
    public ConcurrentKafkaListenerContainerFactory<String, String>
    inboxListenerContainerFactory(ConsumerFactory<String, String> consumerFactory,
                                  KafkaConsumerConfiguration configuration) {
        var factory = new ConcurrentKafkaListenerContainerFactory<String, String>();
        factory.setConsumerFactory(consumerFactory);

        // Manual commit: после успешной обработки в listener'е
        factory.getContainerProperties().setAckMode(ContainerProperties.AckMode.MANUAL);
        factory.setConcurrency(configuration.concurrency());
        factory.getContainerProperties().setPollTimeout(configuration.pollTimeoutMs());
        return factory;
    }

    @Bean
    public DefaultMessageHandlerMethodFactory kafkaMessageHandlerMethodFactory() {
        return new DefaultMessageHandlerMethodFactory();
    }

    @Bean
    public InboxKafkaListenerRegistrar inboxKafkaListenerRegistrar(
            KafkaListenerEndpointRegistry registry,
            KafkaListenerContainerFactory<?> inboxListenerContainerFactory,
            KafkaConsumerConfiguration inboxConfiguration,
            InboxKafkaListener handler,
            DefaultMessageHandlerMethodFactory messageHandlerMethodFactory
    ) {
        return new InboxKafkaListenerRegistrar(
                registry,
                inboxListenerContainerFactory,
                inboxConfiguration,
                handler,
                messageHandlerMethodFactory
        );
    }
}
