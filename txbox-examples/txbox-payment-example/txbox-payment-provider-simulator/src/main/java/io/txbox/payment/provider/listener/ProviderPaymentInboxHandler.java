package io.txbox.payment.provider.listener;

import com.somecompany.payment.event.PaymentEvents;
import io.txbox.consumer.annotation.InboxEventHandler;
import io.txbox.consumer.annotation.InboxEventListener;
import io.txbox.consumer.model.InboundEventContext;
import io.txbox.payment.provider.service.ProviderPaymentService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;

/**
 * Приём команд от payment-service.
 *
 * <p>На методе намеренно нет {@code @Transactional}: транзакцию открывает
 * {@code InboxKafkaListener}, и обработка вместе с отметкой в inbox идёт в одной TX.
 */
@InboxEventListener(source = PaymentEvents.AGGREGATE_TYPE)
@Slf4j
@RequiredArgsConstructor
public class ProviderPaymentInboxHandler {

    private final ProviderPaymentService providerPaymentService;

    @InboxEventHandler(eventType = "payment.execution-requested")
    public void onExecutionRequested(PaymentEvents.ExecutionRequested event, InboundEventContext context) {
        log.info("payment.execution-requested: paymentId={}, messageId={}",
                event.paymentId(), context.messageId());
        providerPaymentService.accept(event);
    }
}
