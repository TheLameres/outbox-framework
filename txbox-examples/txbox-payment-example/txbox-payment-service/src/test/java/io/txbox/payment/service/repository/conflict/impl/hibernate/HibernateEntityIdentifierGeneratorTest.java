package io.txbox.payment.service.repository.conflict.impl.hibernate;

import io.txbox.payment.service.PaymentServiceApplication;
import io.txbox.payment.service.TestContainersConfiguration;
import io.txbox.payment.service.domain.PaymentEntity;
import io.txbox.payment.service.domain.PaymentEntity_;
import lombok.extern.slf4j.Slf4j;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.transaction.annotation.Transactional;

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
class HibernateEntityIdentifierGeneratorTest {

    @Autowired
    HibernateEntityIdentifierGenerator entityIdentifierGenerator;

    @Test
    @Transactional
    void generatorIdentifier() {
        var paymentEntity = new PaymentEntity();
        entityIdentifierGenerator.generatorIdentifier(paymentEntity);

    }
}