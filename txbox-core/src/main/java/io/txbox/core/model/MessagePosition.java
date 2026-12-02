package io.txbox.core.model;

/**
 * Транспорт-нейтральная позиция входящего сообщения inbox.
 *
 * <p>Sealed-иерархия: exhaustive switch без default ловит добавление нового
 * транспорта компилятором. Nullable-координаты отклонены — они размазывали бы
 * проверки по коду.
 */
public sealed interface MessagePosition
        permits MessagePosition.Kafka, MessagePosition.RabbitMq {

    /**
     * Kafka-позиция: партиция + смещение — ключ позиционной дедупликации
     * (уникальный индекс в БД по этой паре).
     */
    record Kafka(int partition, long offset) implements MessagePosition {
    }

    /**
     * RabbitMQ-позиция: координат нет. Позиционной дедупликации не существует —
     * дедупликация выполняется только по messageId. deliveryTag не храним:
     * он живёт в рамках одного канала и не годится как ключ между redelivery.
     */
    record RabbitMq() implements MessagePosition {
    }
}
