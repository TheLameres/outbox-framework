package io.txbox.payment.service.repository.conflict.api;

public final class OnConflictValues {

    private OnConflictValues() {
    }

    public static <T, Y> OnConflictValue<T, Y> excluded() {
        return new ExcludedValue<>();
    }

    public static <T, Y> OnConflictValue<T, Y> value(Y value) {
        return new LiteralValue<>(value);
    }
}
