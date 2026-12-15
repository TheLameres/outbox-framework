package io.txbox.payment.provider.service;

import java.util.UUID;

public class ProviderPaymentConflictException extends RuntimeException {

    public ProviderPaymentConflictException(UUID paymentId, String currentStatus, String requestedStatus) {
        super("Payment " + paymentId + " is already " + currentStatus
                + " and cannot transition to " + requestedStatus);
    }
}
