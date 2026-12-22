package io.txbox.payment.service.repository.conflict.impl;

import io.txbox.payment.service.repository.conflict.api.OnConflictAction;

public record DoNothingOnConflictAction<T>(String constraintName) implements OnConflictAction<T> {
}
