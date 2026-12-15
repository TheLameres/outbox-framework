package io.txbox.payment.service.domain;

import jakarta.persistence.CascadeType;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.FetchType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.OneToMany;
import jakarta.persistence.OrderBy;
import jakarta.persistence.Table;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

@Entity
@Table(name = "reconciliation_run")
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class ReconciliationRunEntity {

    @Id
    private UUID id;

    @Column(name = "statement_id", nullable = false, updatable = false)
    private UUID statementId;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    @OneToMany(cascade = CascadeType.ALL, orphanRemoval = true, fetch = FetchType.LAZY)
    @JoinColumn(name = "run_id", nullable = false)
    @OrderBy("providerPaymentId ASC")
    private List<StatementLineEntity> lines = new ArrayList<>();

    @OneToMany(cascade = CascadeType.ALL, orphanRemoval = true, fetch = FetchType.LAZY)
    @JoinColumn(name = "run_id", nullable = false)
    @OrderBy("createdAt ASC")
    private List<ReconciliationBreakEntity> breaks = new ArrayList<>();

    public static ReconciliationRunEntity of(UUID statementId) {
        var entity = new ReconciliationRunEntity();
        entity.id = UUID.randomUUID();
        entity.statementId = statementId;
        entity.createdAt = Instant.now();
        return entity;
    }

    public void addLine(StatementLineEntity line) {
        lines.add(line);
    }

    public void addBreak(ReconciliationBreakEntity reconciliationBreak) {
        breaks.add(reconciliationBreak);
    }
}
