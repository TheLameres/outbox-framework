package io.txbox.payment.service.repository.conflict.api;

@FunctionalInterface
public interface OnConflict<T> {

    OnConflictAction<T> configure(OnConflictBuilder<T> builder);

}
