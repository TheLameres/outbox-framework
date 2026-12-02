package io.txbox.consumer.jpa.store;

import io.txbox.consumer.jpa.entity.InboxMessageEntity;
import io.txbox.consumer.jpa.repository.InboxJpaRepository;
import io.txbox.core.model.InboxMessage;
import io.txbox.core.model.MessagePosition;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.Mockito.*;

/**
 * Транспорт-нейтральная позиция в JpaInboxStore: позиция без координат
 * (RabbitMQ) не участвует в позиционной дедупликации.
 */
class JpaInboxStoreTest {

    InboxJpaRepository repository = mock(InboxJpaRepository.class);
    JpaInboxStore store = new JpaInboxStore(repository);

    private static InboxMessage message(MessagePosition position) {
        return new InboxMessage(UUID.randomUUID(), "Order", "id-1", "Ping", "{}",
                new LinkedHashMap<>(), Instant.now(), Instant.now(), position);
    }

    @Test
    void twoRabbitMqMessagesWithoutCoordinates_doNotConflict() {
        when(repository.existsById(any())).thenReturn(false);

        store.save(message(new MessagePosition.RabbitMq()));
        store.save(message(new MessagePosition.RabbitMq()));

        // Обе записи вставлены: позиционная проверка для RabbitMQ не выполняется,
        // конфликта по (NULL, NULL) нет — PostgreSQL считает NULL-ы различными.
        verify(repository, never()).findByPartitionAndOffset(anyInt(), anyLong());
        verify(repository, times(2)).save(any(InboxMessageEntity.class));
    }

    @Test
    void rabbitMqPosition_isNeverFoundByPosition() {
        assertThat(store.findByPosition(new MessagePosition.RabbitMq())).isEmpty();
        verify(repository, never()).findByPartitionAndOffset(anyInt(), anyLong());
    }

    @Test
    void kafkaPosition_isLookedUpByCoordinates() {
        var position = new MessagePosition.Kafka(0, 42L);
        when(repository.findByPartitionAndOffset(0, 42L)).thenReturn(Optional.empty());

        assertThat(store.findByPosition(position)).isEmpty();
        verify(repository).findByPartitionAndOffset(0, 42L);
    }

    @Test
    void kafkaDuplicateByCoordinates_isSkippedOnSave() {
        var position = new MessagePosition.Kafka(0, 42L);
        when(repository.findByPartitionAndOffset(0, 42L))
                .thenReturn(Optional.of(InboxMessageEntity.from(message(position))));

        store.save(message(position));

        verify(repository, never()).save(any());
    }
}
