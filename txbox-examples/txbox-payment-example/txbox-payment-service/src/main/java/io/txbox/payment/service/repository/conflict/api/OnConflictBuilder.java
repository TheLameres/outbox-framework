package io.txbox.payment.service.repository.conflict.api;

import java.util.function.Consumer;

public interface OnConflictBuilder<T> {
    OnConflictBuilder<T> conflictOnConstraint(String constraintName);
    OnConflictAction<T> doNothing();

    OnConflictAction<T> doUpdate(
            Consumer<OnConflictUpdateBuilder<T>> update
    );
}
