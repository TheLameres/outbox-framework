package io.txbox.payment.service.repository.conflict.impl.hibernate;

import io.txbox.payment.service.repository.conflict.api.EntityIdentifierGenerator;
import jakarta.persistence.EntityManager;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.hibernate.engine.spi.SessionImplementor;
import org.hibernate.generator.BeforeExecutionGenerator;
import org.hibernate.generator.EventType;
import org.springframework.stereotype.Component;

@Component
@RequiredArgsConstructor
public class HibernateEntityIdentifierGenerator implements EntityIdentifierGenerator {

    private final EntityManager entityManager;

    @Override
    public void generatorIdentifier(Object entity) {
        var sessionImplementor = entityManager.unwrap(SessionImplementor.class);
        var entityPersister = sessionImplementor.getEntityPersister(null, entity);
        var generator = entityPersister.getGenerator();
        if (generator instanceof BeforeExecutionGenerator beforeExecutionGenerator) {
            if (entityPersister.getIdentifier(entity, sessionImplementor) == null) {
                var id = beforeExecutionGenerator.generate(sessionImplementor, entity, null, EventType.INSERT);
                entityPersister.setIdentifier(entity, id, sessionImplementor);
            }

        }
    }
}
