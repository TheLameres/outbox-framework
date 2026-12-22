package io.txbox.payment.service.repository.conflict.impl;

import io.txbox.payment.service.repository.conflict.api.OnConflictAssignment;
import io.txbox.payment.service.repository.conflict.api.OnConflictUpdateBuilder;
import io.txbox.payment.service.repository.conflict.api.OnConflictValue;
import jakarta.persistence.metamodel.SingularAttribute;
import java.util.ArrayList;
import java.util.List;

final class DefaultOnConflictUpdateBuilder<T>
        implements OnConflictUpdateBuilder<T> {

    private final List<OnConflictAssignment<T, ?>> assignments =
            new ArrayList<>();

    @Override
    public <Y> OnConflictUpdateBuilder<T> set(
            SingularAttribute<? super T, Y> attribute,
            OnConflictValue<T, Y> value
    ) {
        assignments.add(
                new DefaultOnConflictAssignment<>(attribute, value)
        );

        return this;
    }

    List<OnConflictAssignment<T, ?>> build() {
        if (assignments.isEmpty()) {
            throw new IllegalStateException(
                    "At least one assignment must be specified for DO UPDATE"
            );
        }

        return List.copyOf(assignments);
    }
}
