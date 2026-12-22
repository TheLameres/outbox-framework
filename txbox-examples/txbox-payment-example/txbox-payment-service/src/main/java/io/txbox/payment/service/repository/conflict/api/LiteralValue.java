package io.txbox.payment.service.repository.conflict.api;

public record LiteralValue<T, Y>(Y value)
        implements OnConflictValue<T, Y> {
}