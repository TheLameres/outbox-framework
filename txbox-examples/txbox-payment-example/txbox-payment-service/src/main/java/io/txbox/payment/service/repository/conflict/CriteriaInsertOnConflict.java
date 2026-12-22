package io.txbox.payment.service.repository.conflict;

import io.txbox.payment.service.repository.conflict.api.OnConflict;

public interface CriteriaInsertOnConflict<T> {
    int saveOnConflict(T entity, OnConflict<T> onConflict);

    int saveOnConflictDoNothing(T entity, String constraintName);
}
