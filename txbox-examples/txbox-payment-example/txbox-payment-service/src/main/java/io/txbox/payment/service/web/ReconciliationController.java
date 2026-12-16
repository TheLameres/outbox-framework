package io.txbox.payment.service.web;

import io.txbox.payment.api.ReconciliationApi;
import io.txbox.payment.api.ReconciliationRunResponse;
import io.txbox.payment.service.service.ReconciliationService;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RestController;

import java.util.UUID;

@RestController
@RequiredArgsConstructor
public class ReconciliationController implements ReconciliationApi {

    private final ReconciliationService reconciliationService;

    @Override
    public ReconciliationRunResponse run() {
        return reconciliationService.run();
    }

    @Override
    public ReconciliationRunResponse get(@PathVariable UUID id) {
        return reconciliationService.get(id);
    }
}
