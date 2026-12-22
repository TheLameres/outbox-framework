package io.txbox.payment.service.repository.conflict.api;

import jakarta.persistence.metamodel.SingularAttribute;

public interface OnConflictUpdateBuilder<T> {
    <Y> OnConflictUpdateBuilder<T> set(
            SingularAttribute<? super T, Y> attribute,
            OnConflictValue<T, Y> value
    );
}
