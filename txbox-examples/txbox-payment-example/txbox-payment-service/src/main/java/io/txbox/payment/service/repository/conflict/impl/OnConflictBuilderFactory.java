package io.txbox.payment.service.repository.conflict.impl;

import io.txbox.payment.service.repository.conflict.api.OnConflictBuilder;

@FunctionalInterface
public interface OnConflictBuilderFactory {

    <T> OnConflictBuilder<T> create(Class<T> entityType);

}
