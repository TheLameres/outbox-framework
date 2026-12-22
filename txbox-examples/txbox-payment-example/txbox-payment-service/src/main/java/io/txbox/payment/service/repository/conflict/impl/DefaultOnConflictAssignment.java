package io.txbox.payment.service.repository.conflict.impl;


import io.txbox.payment.service.repository.conflict.api.OnConflictAssignment;
import io.txbox.payment.service.repository.conflict.api.OnConflictValue;
import jakarta.persistence.metamodel.SingularAttribute;
import java.util.Objects;

public record DefaultOnConflictAssignment<T, Y>(
        SingularAttribute<? super T, Y> attribute,
        OnConflictValue<T, Y> value
) implements OnConflictAssignment<T, Y> {

    public DefaultOnConflictAssignment {
        Objects.requireNonNull(attribute, "Attribute must not be null");
        Objects.requireNonNull(value, "Value must not be null");
    }
}