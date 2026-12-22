package io.txbox.payment.service.repository.conflict.api;

import jakarta.persistence.metamodel.SingularAttribute;

public interface OnConflictAssignment<T, Y> {

    SingularAttribute<? super T, Y> attribute();

    OnConflictValue<T, Y> value();
}
