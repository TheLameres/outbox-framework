package io.txbox.consumer.outcome;

import java.util.UUID;

/**
 * Исход обработки входящего события. Sealed-иерархия вместо boolean/исключений.
 *
 * <p>Success → сохранить PROCESSED; Kafka подтверждает offset, RabbitMQ завершает обработку с ack.
 * <p>Retryable → бросить исключение и откатить TX: Kafka повторяет offset без ack,
 * RabbitMQ запускает retry-интерцептор (save в inbox тоже откатывается).
 * <p>Fatal → сохранить FAILED; Kafka подтверждает offset для DLQ error handler,
 * RabbitMQ коммитит TX и делает reject без requeue в DLQ.
 * <p>Skipped → сохранить SKIPPED и подтвердить сообщение (дубликат или фильтр).
 */
public sealed interface ProcessingOutcome permits
        ProcessingOutcome.Success,
        ProcessingOutcome.Retryable,
        ProcessingOutcome.Fatal,
        ProcessingOutcome.Skipped {

    UUID messageId();

    /**
     * Успешно обработано: PROCESSED в inbox и ack в Kafka/RabbitMQ.
     */
    record Success(UUID messageId) implements ProcessingOutcome {
    }

    /**
     * Временная ошибка (DB transient, timeout, вспомогательный сервис недоступен).
     * Listener бросает исключение для Kafka retry без ack или RabbitMQ retry с откатом TX.
     */
    record Retryable(UUID messageId, String reason, Throwable cause)
            implements ProcessingOutcome {
    }

    /**
     * Постоянная ошибка (invalid payload, business logic violated).
     * FAILED сохраняется в inbox; Kafka подтверждает offset, RabbitMQ делает reject без requeue.
     */
    record Fatal(UUID messageId, String reason, Throwable cause)
            implements ProcessingOutcome {
    }

    /**
     * Сообщение пропущено намеренно (дубликат через wasProcessed, фильтр).
     * SKIPPED сохраняется в inbox, сообщение подтверждается.
     */
    record Skipped(UUID messageId, String reason)
            implements ProcessingOutcome {
    }

}
