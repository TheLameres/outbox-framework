package io.txbox.payment.service.web;

import io.txbox.payment.service.service.ReconciliationService;
import io.txbox.payment.service.web.dto.ReconciliationRunResponse;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.UUID;

@RestController
@RequestMapping("/api/reconciliations")
@RequiredArgsConstructor
public class ReconciliationController {

    private final ReconciliationService reconciliationService;

    @PostMapping("/run")
    public ReconciliationRunResponse run() {
        return reconciliationService.run();
    }

    @GetMapping("/{id}")
    public ReconciliationRunResponse get(@PathVariable UUID id) {
        return reconciliationService.get(id);
    }
}
