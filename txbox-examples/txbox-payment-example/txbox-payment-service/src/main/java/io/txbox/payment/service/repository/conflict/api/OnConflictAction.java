package io.txbox.payment.service.repository.conflict.api;

public interface OnConflictAction<T> {
    String constraintName();
}
