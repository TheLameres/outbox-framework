package io.txbox.payment.service.repository.conflict.impl.hibernate;

import io.txbox.payment.service.PaymentServiceApplication;
import io.txbox.payment.service.TestContainersConfiguration;
import io.txbox.payment.service.domain.PaymentEntity;
import io.txbox.payment.service.repository.conflict.api.EntityLifecycleExecutor;
import java.time.Instant;
import lombok.extern.slf4j.Slf4j;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;

import static org.junit.jupiter.api.Assertions.*;

@SpringBootTest(
        classes = PaymentServiceApplication.class,
        properties = {
                "spring.kafka.consumer.auto-offset-reset=earliest",
                "txbox.consumer.kafka.group-id=payment-service-test-${random.uuid}",
                "txbox.consumer.kafka.poll-timeout-ms=1000",
                "payment.provider.base-url=http://localhost:1",
                "logging.level.org.hibernate.SQL=DEBUG"
        })
@Import(TestContainersConfiguration.class)
@Slf4j
class JpaEntityLifecycleExecutorTest {

    @Autowired
    EntityLifecycleExecutor entityLifecycleExecutor;

    @Test
    void prePersist() {
        var paymentEntity = new PaymentEntity();
        log.info("PaymentEntity: {}", paymentEntity);
        entityLifecycleExecutor.prePersist(paymentEntity);
        log.info("PaymentEntity: {}", paymentEntity);
    }

    @Test
    void prePersistKeepsCallerSetTimestamps() {
        var createdAt = Instant.parse("2026-12-22T10:00:00Z");
        var updatedAt = Instant.parse("2026-12-22T10:00:01Z");
        var paymentEntity = new PaymentEntity();
        paymentEntity.setCreatedAt(createdAt);
        paymentEntity.setUpdatedAt(updatedAt);

        entityLifecycleExecutor.prePersist(paymentEntity);

        // Контракт prePersist: установленные вызывающим значения не затираются.
        assertSame(createdAt, paymentEntity.getCreatedAt(), "prePersist не должен затирать установленный createdAt");
        assertSame(updatedAt, paymentEntity.getUpdatedAt(), "prePersist не должен затирать установленный updatedAt");
    }
}