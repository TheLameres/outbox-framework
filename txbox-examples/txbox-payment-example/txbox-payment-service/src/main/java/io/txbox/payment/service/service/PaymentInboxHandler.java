package io.txbox.payment.service.service;

import com.somecompany.payment.event.ProviderPaymentEvents;
import io.txbox.consumer.annotation.InboxEventHandler;
import io.txbox.consumer.annotation.InboxEventListener;
import io.txbox.consumer.model.InboundEventContext;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;

import java.util.UUID;

/**
 * Inbox-обработчики ответов provider-simulator.
 *
 * <p>Методы НЕ помечены {@code @Transactional}: транзакцию уже открывает
 * {@code InboxKafkaListener}, и вызовы {@link PaymentSettlementService} присоединяются
 * к ней — изменение денег/статуса и отметка inbox коммитятся атомарно.
 */
@Slf4j
@InboxEventListener(source = ProviderPaymentEvents.AGGREGATE_TYPE)
@RequiredArgsConstructor
public class PaymentInboxHandler {

    private final PaymentSettlementService settlementService;

    @InboxEventHandler(eventType = "provider.payment-accepted")
    public void onAccepted(ProviderPaymentEvents.PaymentAccepted event, InboundEventContext context) {
        log.info("Received provider.payment-accepted: paymentId={}, messageId={}",
                event.paymentId(), context.messageId());
        var providerPaymentId = event.providerPaymentId() != null
                ? UUID.fromString(event.providerPaymentId())
                : null;
        settlementService.onAccepted(event.paymentId(), providerPaymentId);
    }

    @InboxEventHandler(eventType = "provider.payment-succeeded")
    public void onSucceeded(ProviderPaymentEvents.PaymentSucceeded event, InboundEventContext context) {
        log.info("Received provider.payment-succeeded: paymentId={}, messageId={}",
                event.paymentId(), context.messageId());
        settlementService.onSucceeded(event.paymentId(), event.amount(), event.currency());
    }

    @InboxEventHandler(eventType = "provider.payment-rejected")
    public void onRejected(ProviderPaymentEvents.PaymentRejected event, InboundEventContext context) {
        log.info("Received provider.payment-rejected: paymentId={}, messageId={}",
                event.paymentId(), context.messageId());
        settlementService.onRejected(event.paymentId(), event.amount(), event.currency(), event.reason());
    }
}
