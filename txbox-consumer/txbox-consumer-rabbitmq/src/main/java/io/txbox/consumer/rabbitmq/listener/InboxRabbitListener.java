package io.txbox.consumer.rabbitmq.listener;

import io.txbox.consumer.kafka.dispatcher.InboxEventDispatcher;
import io.txbox.consumer.model.InboundEventContext;
import io.txbox.consumer.outcome.ProcessingOutcome;
import io.txbox.consumer.store.InboxStore;
import io.txbox.rabbitmq.converter.InboxMessageRabbitConverter;
import lombok.extern.slf4j.Slf4j;
import org.springframework.amqp.AmqpRejectAndDontRequeueException;
import org.springframework.amqp.core.Message;
import org.springframework.transaction.annotation.Transactional;

/**
 * RabbitMQ-слушатель входящих событий — зеркало {@code InboxKafkaListener}
 * (design.md D5).
 *
 * <p>Цикл обработки (одна TX):
 * <ol>
 *   <li>Дедупликация по messageId (позиционной дедупликации в RabbitMQ нет)</li>
 *   <li>save → dispatch → applyOutcome</li>
 *   <li>Success/Skipped — нормальный возврат (ack); Fatal —
 *   {@link AmqpRejectAndDontRequeueException} с коммитом TX (noRollbackFor),
 *   чтобы markFailed сохранился, а сообщение ушло в DLQ без retry;
 *   Retryable — RuntimeException с откатом TX (включая save) для
 *   retry-интерцептора контейнера</li>
 * </ol>
 *
 * <p>Обработчики {@code @InboxEventHandler} исполняются внутри этой TX
 * без собственной {@code @Transactional} — инвариант AGENTS.md.
 */
@Slf4j
public class InboxRabbitListener {

    private final InboxStore store;
    private final InboxEventDispatcher dispatcher;

    public InboxRabbitListener(InboxStore store, InboxEventDispatcher dispatcher) {
        this.store = store;
        this.dispatcher = dispatcher;
    }

    @Transactional(noRollbackFor = AmqpRejectAndDontRequeueException.class)
    public void listen(Message amqpMessage) {
        var converted = InboxMessageRabbitConverter.toInboxMessage(amqpMessage);
        if (converted.isEmpty()) {
            // Без идентификатора дедупликация невозможна — фатальное сообщение:
            // reject без requeue → DLQ, а не бесконечный retry (design.md, Risks).
            throw new AmqpRejectAndDontRequeueException(
                    "message has neither txbox-message-id header nor AMQP messageId");
        }
        var message = converted.get();
        var messageId = message.messageId();

        try {
            // 1. Дедупликация по messageId: завершённое сообщение не обрабатываем
            //    повторно и не перезаписываем его терминальный статус.
            if (store.wasProcessed(messageId)) {
                log.debug("Inbox duplicate skipped: messageId={}", messageId);
                return; // ack
            }

            // 2. Сохраняем как RECEIVED в той же TX, что и handler
            store.save(message);

            // 3. Диспетчеризуем
            var context = new InboundEventContext(
                    messageId, message.source(), message.sourceId(), message.eventType(),
                    message.headers(), message.timestamp(), message.receivedAt());
            ProcessingOutcome outcome = dispatcher.dispatch(message, context, false);

            // 4. Применяем исход
            applyOutcome(outcome);

        } catch (AmqpRejectAndDontRequeueException e) {
            throw e; // Fatal-путь: контейнер сделает reject без requeue
        } catch (Exception e) {
            log.error("Inbox processing failed: messageId={}", messageId, e);
            throw e; // retry-интерцептор / откат TX
        }
    }

    private void applyOutcome(ProcessingOutcome outcome) {
        switch (outcome) {
            case ProcessingOutcome.Success s -> store.markProcessed(s.messageId());
            case ProcessingOutcome.Skipped sk -> store.markSkipped(sk.messageId(), sk.reason());
            case ProcessingOutcome.Fatal f -> {
                store.markFailed(f.messageId(), f.reason());
                log.error("Event fatal: messageId={}, reason={}", f.messageId(), f.reason(), f.cause());
                // noRollbackFor: TX коммитится (markFailed сохраняется), исключение
                // уходит контейнеру → reject без requeue → DLQ, минуя retry-интерцептор.
                throw new AmqpRejectAndDontRequeueException(
                        "Inbox processing fatal: messageId=" + f.messageId()
                                + ", reason=" + f.reason(), f.cause());
            }
            case ProcessingOutcome.Retryable r -> {
                // Исключение откатывает TX вместе с save() — записи в inbox не
                // остаётся, redelivery выполняет обработку заново (как в Kafka-пути).
                log.warn("Event retryable: messageId={}, reason={}", r.messageId(), r.reason());
                throw new RuntimeException(
                        "Inbox processing retryable: messageId=" + r.messageId()
                                + ", reason=" + r.reason(), r.cause());
            }
        }
    }
}
