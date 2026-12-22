package io.txbox.payment.service.repository.conflict.api;

public record ExcludedValue<T, Y>()
        implements OnConflictValue<T, Y> {
}
