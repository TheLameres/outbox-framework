package io.txbox.payment.service.web.mapper;

import io.txbox.payment.api.ReconciliationRunResponse;
import io.txbox.payment.service.domain.ReconciliationBreakEntity;
import io.txbox.payment.service.domain.ReconciliationRunEntity;
import io.txbox.payment.service.domain.StatementLineEntity;

/** Маппер запуска сверки в контрактный DTO {@link ReconciliationRunResponse}. */
public final class ReconciliationRunResponseMapper {

    private ReconciliationRunResponseMapper() {
    }

    public static ReconciliationRunResponse toResponse(ReconciliationRunEntity run) {
        var lines = run.getLines().stream()
                .map(ReconciliationRunResponseMapper::toLine)
                .toList();
        var breaks = run.getBreaks().stream()
                .map(ReconciliationRunResponseMapper::toBreak)
                .toList();
        return new ReconciliationRunResponse(run.getId(), run.getStatementId(), run.getCreatedAt(), lines, breaks);
    }

    private static ReconciliationRunResponse.Line toLine(StatementLineEntity l) {
        return new ReconciliationRunResponse.Line(l.getPaymentId(), l.getProviderPaymentId(), l.getAmount(),
                l.getCurrency(), l.getExternalStatus(), l.getClassification());
    }

    private static ReconciliationRunResponse.Break toBreak(ReconciliationBreakEntity b) {
        return new ReconciliationRunResponse.Break(b.getBreakType(), b.getPaymentId(), b.getProviderPaymentId(),
                b.getDetails());
    }
}
