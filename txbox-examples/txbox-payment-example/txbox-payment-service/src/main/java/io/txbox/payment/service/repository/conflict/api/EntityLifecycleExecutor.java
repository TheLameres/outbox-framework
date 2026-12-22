package io.txbox.payment.service.repository.conflict.api;

public interface EntityLifecycleExecutor {
    void prePersist(Object entity);
}
