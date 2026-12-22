package io.txbox.payment.service.repository.conflict.impl;

import io.txbox.payment.service.repository.conflict.api.OnConflictAction;
import io.txbox.payment.service.repository.conflict.api.OnConflictAssignment;
import java.util.List;

public record DoUpdateOnConflictAction<T>(
        String constraintName,
        List<OnConflictAssignment<T, ?>> assignments
) implements OnConflictAction<T> {
}
