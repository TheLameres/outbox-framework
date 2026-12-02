package io.txbox.consumer.rabbitmq.listener;

import io.txbox.consumer.kafka.dispatcher.InboxEventDispatcher;
import io.txbox.consumer.outcome.ProcessingOutcome;
import io.txbox.consumer.store.InboxStore;
import io.txbox.core.header.TxBoxHeaders;
import org.junit.jupiter.api.Test;
import org.springframework.amqp.AmqpRejectAndDontRequeueException;
import org.springframework.amqp.core.Message;
import org.springframework.amqp.core.MessageProperties;
import org.springframework.transaction.annotation.Transactional;

import java.nio.charset.StandardCharsets;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

class InboxRabbitListenerTest {

    InboxStore store = mock(InboxStore.class);
    InboxEventDispatcher dispatcher = mock(InboxEventDispatcher.class);
    InboxRabbitListener listener = new InboxRabbitListener(store, dispatcher);

    final UUID id = UUID.randomUUID();

    private Message amqpMessage() {
        var properties = new MessageProperties();
        properties.setMessageId(id.toString());
        properties.setHeader(TxBoxHeaders.MESSAGE_ID, id.toString());
        properties.setHeader(TxBoxHeaders.EVENT_TYPE, "Ping");
        properties.setHeader(TxBoxHeaders.AGGREGATE_TYPE, "Order");
        return new Message("{}".getBytes(StandardCharsets.UTF_8), properties);
    }

    @Test
    void success_marksProcessed_andReturnsNormally() {
        when(store.wasProcessed(id)).thenReturn(false);
        when(dispatcher.dispatch(any(), any(), eq(false)))
                .thenReturn(new ProcessingOutcome.Success(id));

        assertThatCode(() -> listener.listen(amqpMessage())).doesNotThrowAnyException();

        verify(store).save(any());
        verify(store).markProcessed(id);
    }

    @Test
    void skipped_marksSkipped_andReturnsNormally() {
        when(store.wasProcessed(id)).thenReturn(false);
        when(dispatcher.dispatch(any(), any(), eq(false)))
                .thenReturn(new ProcessingOutcome.Skipped(id, "no handlers registered"));

        assertThatCode(() -> listener.listen(amqpMessage())).doesNotThrowAnyException();

        verify(store).markSkipped(id, "no handlers registered");
    }

    @Test
    void fatal_marksFailed_andRejectsWithoutRequeue() {
        when(store.wasProcessed(id)).thenReturn(false);
        when(dispatcher.dispatch(any(), any(), eq(false)))
                .thenReturn(new ProcessingOutcome.Fatal(id, "invalid payload", new IllegalArgumentException()));

        assertThatThrownBy(() -> listener.listen(amqpMessage()))
                .isInstanceOf(AmqpRejectAndDontRequeueException.class);

        verify(store).markFailed(eq(id), any());
    }

    @Test
    void fatal_doesNotRollbackTransaction() throws Exception {
        // noRollbackFor — единственное, что отличает Fatal-коммит от Retryable-отката:
        // без него AmqpRejectAndDontRequeueException (RuntimeException) откатил бы
        // TX вместе с markFailed (design.md D5).
        var transactional = InboxRabbitListener.class
                .getMethod("listen", Message.class)
                .getAnnotation(Transactional.class);

        assertThat(transactional).isNotNull();
        assertThat(transactional.noRollbackFor())
                .contains(AmqpRejectAndDontRequeueException.class);
    }

    @Test
    void retryable_throwsRuntime_forRetryInterceptor_andMarksNothingTerminal() {
        when(store.wasProcessed(id)).thenReturn(false);
        when(dispatcher.dispatch(any(), any(), anyBoolean()))
                .thenReturn(new ProcessingOutcome.Retryable(id, "db down", new RuntimeException()));

        // Не AmqpRejectAndDontRequeueException: обычный RuntimeException уходит
        // retry-интерцептору и откатывает TX вместе с save().
        assertThatThrownBy(() -> listener.listen(amqpMessage()))
                .isInstanceOf(RuntimeException.class)
                .isNotInstanceOf(AmqpRejectAndDontRequeueException.class);

        verify(store, never()).markProcessed(any());
        verify(store, never()).markFailed(any(), any());
        verify(store, never()).markSkipped(any(), any());
    }

    @Test
    void duplicateCompletedMessageId_ackedWithoutDispatch() {
        when(store.wasProcessed(id)).thenReturn(true);

        assertThatCode(() -> listener.listen(amqpMessage())).doesNotThrowAnyException();

        verify(dispatcher, never()).dispatch(any(), any(), anyBoolean());
        verify(store, never()).save(any());
        verify(store, never()).markProcessed(any());
        verify(store, never()).markFailed(any(), any());
        verify(store, never()).markSkipped(any(), any());
    }

    @Test
    void messageWithoutAnyId_isRejectedAsFatal() {
        var noId = new Message("{}".getBytes(StandardCharsets.UTF_8), new MessageProperties());

        assertThatThrownBy(() -> listener.listen(noId))
                .isInstanceOf(AmqpRejectAndDontRequeueException.class);

        verifyNoInteractions(store, dispatcher);
    }
}
