package io.txbox.payment.service.repository.conflict.impl.hibernate;

import io.txbox.payment.service.repository.conflict.api.ExcludedValue;
import io.txbox.payment.service.repository.conflict.api.LiteralValue;
import io.txbox.payment.service.repository.conflict.api.OnConflictAction;
import io.txbox.payment.service.repository.conflict.api.OnConflictAssignment;
import io.txbox.payment.service.repository.conflict.impl.DoNothingOnConflictAction;
import io.txbox.payment.service.repository.conflict.impl.DoUpdateOnConflictAction;
import jakarta.persistence.metamodel.SingularAttribute;
import org.hibernate.query.criteria.JpaConflictClause;
import org.hibernate.query.criteria.JpaConflictUpdateAction;
import org.hibernate.query.criteria.JpaCriteriaInsertValues;

public class HibernateOnConflictExecutor {

    public <T> void execute(
            JpaCriteriaInsertValues<T> insertValues,
            OnConflictAction<T> action
    ) {
        switch (action) {
            case DoNothingOnConflictAction<T> doNothing -> executeDoNothing(insertValues, doNothing);
            case DoUpdateOnConflictAction<T> doUpdate -> executeDoUpdate(insertValues, doUpdate);
            case null, default -> throw new UnsupportedOperationException(
                    "Unsupported conflict action: " + action.getClass().getName()
            );
        }
    }

    private <T> void executeDoNothing(
            JpaCriteriaInsertValues<T> insertValues,
            DoNothingOnConflictAction<T> action
    ) {
        var conflictClause = insertValues.createConflictClause()
                .conflictOnConstraint(action.constraintName())
                .onConflictDoNothing();

        insertValues.onConflict(conflictClause);
    }


    private <T> void executeDoUpdate(
            JpaCriteriaInsertValues<T> insertValues,
            DoUpdateOnConflictAction<T> action
    ) {
        var conflictClause = insertValues.createConflictClause()
                .conflictOnConstraint(action.constraintName());

        var updateAction = conflictClause.onConflictDoUpdate();

        for (var assignment : action.assignments()) {
            applyAssignment(conflictClause, updateAction, assignment);
        }

        insertValues.onConflict(conflictClause);
    }

    private <T, Y> void applyAssignment(
            JpaConflictClause<T> conflictClause,
            JpaConflictUpdateAction<T> updateAction,
            OnConflictAssignment<T, Y> assignment
    ) {
        var attribute = assignment.attribute();
        var value = assignment.value();

        if (value instanceof ExcludedValue<?, ?>) {
            updateAction.set(
                    attribute,
                    conflictClause.getExcludedRoot().get(attribute)
            );
            return;
        }

        if (value instanceof LiteralValue<?, ?> literal) {
            applyLiteral(updateAction, attribute, literal);
            return;
        }

        throw new UnsupportedOperationException(
                "Unsupported conflict value: " + value.getClass().getName()
        );
    }

    private <T, Y> void applyLiteral(
            JpaConflictUpdateAction<T> updateAction,
            SingularAttribute<? super T, Y> attribute,
            LiteralValue<?, ?> literal
    ) {
        @SuppressWarnings("unchecked")
        Y literalValue = (Y) literal.value();

        updateAction.set(attribute, literalValue);
    }
}