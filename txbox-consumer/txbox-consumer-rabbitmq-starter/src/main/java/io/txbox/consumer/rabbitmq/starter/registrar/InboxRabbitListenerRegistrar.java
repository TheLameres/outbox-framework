package io.txbox.consumer.rabbitmq.starter.registrar;

import io.txbox.consumer.rabbitmq.listener.InboxRabbitListener;
import io.txbox.consumer.rabbitmq.starter.config.RabbitMqInboxProperties;
import org.springframework.amqp.core.Message;
import org.springframework.amqp.rabbit.config.SimpleRabbitListenerContainerFactory;
import org.springframework.amqp.rabbit.listener.MethodRabbitListenerEndpoint;
import org.springframework.amqp.rabbit.listener.RabbitListenerEndpointRegistry;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.ApplicationListener;
import org.springframework.messaging.handler.annotation.support.DefaultMessageHandlerMethodFactory;

import java.lang.reflect.Method;

/**
 * Программная регистрация inbox-слушателя RabbitMQ — зеркало
 * {@code InboxKafkaListenerRegistrar}: без аннотаций в библиотечном коде,
 * очередь из properties.
 */
public class InboxRabbitListenerRegistrar implements ApplicationListener<ApplicationReadyEvent> {

    private final RabbitListenerEndpointRegistry registry;
    private final SimpleRabbitListenerContainerFactory inboxRabbitListenerContainerFactory;
    private final RabbitMqInboxProperties properties;
    private final InboxRabbitListener handler;
    private final DefaultMessageHandlerMethodFactory messageHandlerMethodFactory;

    public InboxRabbitListenerRegistrar(
            RabbitListenerEndpointRegistry registry,
            SimpleRabbitListenerContainerFactory inboxRabbitListenerContainerFactory,
            RabbitMqInboxProperties properties,
            InboxRabbitListener handler,
            DefaultMessageHandlerMethodFactory messageHandlerMethodFactory) {
        this.registry = registry;
        this.inboxRabbitListenerContainerFactory = inboxRabbitListenerContainerFactory;
        this.properties = properties;
        this.handler = handler;
        this.messageHandlerMethodFactory = messageHandlerMethodFactory;
    }

    @Override
    public void onApplicationEvent(ApplicationReadyEvent event) {
        var endpoint = new MethodRabbitListenerEndpoint();

        endpoint.setId("inbox-rabbit-listener");
        endpoint.setQueueNames(properties.queue());

        // Указываем Spring-прокси бин — иначе @Transactional не применится!
        endpoint.setBean(handler);
        endpoint.setMethod(resolveMethod());

        endpoint.setMessageHandlerMethodFactory(messageHandlerMethodFactory);

        registry.registerListenerContainer(endpoint, inboxRabbitListenerContainerFactory, true);
    }

    private Method resolveMethod() {
        try {
            return InboxRabbitListener.class.getMethod("listen", Message.class);
        } catch (NoSuchMethodException e) {
            throw new IllegalStateException("Cannot find InboxRabbitListener#listen", e);
        }
    }
}
