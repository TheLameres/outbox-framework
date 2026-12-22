package io.txbox.payment.service.repository.conflict.impl;

import io.txbox.payment.service.repository.conflict.api.OnConflictAction;
import io.txbox.payment.service.repository.conflict.api.OnConflictBuilder;
import io.txbox.payment.service.repository.conflict.api.OnConflictUpdateBuilder;
import java.util.function.Consumer;

final class DefaultOnConflictBuilder<T> implements OnConflictBuilder<T> {

    private String constraintName;

    @Override
    public OnConflictBuilder<T> conflictOnConstraint(String constraintName) {
        if (constraintName == null || constraintName.isBlank()) {
            throw new IllegalArgumentException(
                    "Constraint name must not be null or blank"
            );
        }

        this.constraintName = constraintName;
        return this;
    }

    @Override
    public OnConflictAction<T> doNothing() {
        if (constraintName == null) {
            throw new IllegalStateException(
                    "Constraint name must be specified"
            );
        }

        return new DoNothingOnConflictAction<>(constraintName);
    }

    @Override
    public OnConflictAction<T> doUpdate(
            Consumer<OnConflictUpdateBuilder<T>> update
    ) {
        var builder = new DefaultOnConflictUpdateBuilder<T>();

        update.accept(builder);

        return new DoUpdateOnConflictAction<>(
                constraintName,
                builder.build()
        );
    }
}