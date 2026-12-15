package com.somecompany.payment.domain;

import org.junit.jupiter.api.Test;

import java.util.Arrays;

import static org.assertj.core.api.Assertions.assertThat;

class PaymentStatusTest {

    @Test
    void happyPathFollowsCreatedReservedProcessingCompleted() {
        assertThat(PaymentStatus.CREATED.canTransitionTo(PaymentStatus.RESERVED)).isTrue();
        assertThat(PaymentStatus.RESERVED.canTransitionTo(PaymentStatus.PROCESSING)).isTrue();
        assertThat(PaymentStatus.PROCESSING.canTransitionTo(PaymentStatus.COMPLETED)).isTrue();
    }

    @Test
    void finalEventBeforeAcceptedShortensReservedPath() {
        assertThat(PaymentStatus.RESERVED.canTransitionTo(PaymentStatus.COMPLETED)).isTrue();
        assertThat(PaymentStatus.RESERVED.canTransitionTo(PaymentStatus.REJECTED)).isTrue();
    }

    @Test
    void rejectionIsAllowedBeforeAndAfterAcceptance() {
        assertThat(PaymentStatus.CREATED.canTransitionTo(PaymentStatus.REJECTED)).isTrue();
        assertThat(PaymentStatus.PROCESSING.canTransitionTo(PaymentStatus.REJECTED)).isTrue();
    }

    @Test
    void skippingStagesAndMovingBackwardsAreForbidden() {
        assertThat(PaymentStatus.CREATED.canTransitionTo(PaymentStatus.PROCESSING)).isFalse();
        assertThat(PaymentStatus.CREATED.canTransitionTo(PaymentStatus.COMPLETED)).isFalse();
        assertThat(PaymentStatus.RESERVED.canTransitionTo(PaymentStatus.CREATED)).isFalse();
        assertThat(PaymentStatus.PROCESSING.canTransitionTo(PaymentStatus.RESERVED)).isFalse();
    }

    @Test
    void selfTransitionIsNotAStatusChange() {
        // Повтор сообщения с тем же итогом — no-op на уровне сервиса, а не переход автомата.
        assertThat(Arrays.asList(PaymentStatus.values()))
                .allSatisfy(status -> assertThat(status.canTransitionTo(status)).isFalse());
    }

    @Test
    void completedAndRejectedAreTerminal() {
        assertThat(PaymentStatus.COMPLETED.isTerminal()).isTrue();
        assertThat(PaymentStatus.REJECTED.isTerminal()).isTrue();
        assertThat(PaymentStatus.COMPLETED.allowedTransitions()).isEmpty();
        assertThat(PaymentStatus.REJECTED.allowedTransitions()).isEmpty();

        assertThat(PaymentStatus.CREATED.isTerminal()).isFalse();
        assertThat(PaymentStatus.RESERVED.isTerminal()).isFalse();
        assertThat(PaymentStatus.PROCESSING.isTerminal()).isFalse();
    }
}
