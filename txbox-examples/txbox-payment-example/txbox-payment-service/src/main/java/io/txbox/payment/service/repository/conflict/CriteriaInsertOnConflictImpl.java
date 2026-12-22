package io.txbox.payment.service.repository.conflict;

import io.txbox.payment.service.repository.conflict.api.EntityIdentifierGenerator;
import io.txbox.payment.service.repository.conflict.api.EntityLifecycleExecutor;
import io.txbox.payment.service.repository.conflict.api.OnConflict;
import io.txbox.payment.service.repository.conflict.impl.OnConflictBuilderFactory;
import io.txbox.payment.service.repository.conflict.impl.hibernate.HibernateOnConflictExecutor;
import jakarta.persistence.EntityManager;
import jakarta.persistence.criteria.Expression;
import jakarta.persistence.criteria.Path;
import jakarta.persistence.metamodel.Attribute;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.util.List;
import lombok.RequiredArgsConstructor;
import org.hibernate.Session;

@RequiredArgsConstructor
public class CriteriaInsertOnConflictImpl<T> implements CriteriaInsertOnConflict<T> {

    private final EntityManager entityManager;
    private final EntityLifecycleExecutor entityLifecycleExecutor;
    private final EntityIdentifierGenerator entityIdentifierGenerator;
    private final OnConflictBuilderFactory onConflictBuilderFactory;
    private final HibernateOnConflictExecutor onConflictExecutor;

    private static Object fieldValue(Object entity, Attribute<?, ?> attribute) {
        var name = attribute.getName();
        try {
            if (attribute.getJavaMember() instanceof Method method) {
                return method.invoke(entity);
            }
            var getter = entity.getClass().getMethod("get" + Character.toUpperCase(name.charAt(0)) + name.substring(1));
            return getter.invoke(entity);
        } catch (NoSuchMethodException | IllegalAccessException | InvocationTargetException e) {
            throw new IllegalStateException(
                    "Cannot read attribute %s of %s".formatted(name, entity.getClass()), e);
        }
    }

    public int saveOnConflict(T entity, OnConflict<T> onConflict) {

        var session = this.entityManager.unwrap(Session.class);

        entityIdentifierGenerator.generatorIdentifier(entity);
        entityLifecycleExecutor.prePersist(entity);

        @SuppressWarnings("unchecked")
        var entityClass = (Class<T>) entity.getClass();

        var criteriaBuilder = session.getCriteriaBuilder();
        var criteriaInsertValues = criteriaBuilder.createCriteriaInsertValues(entityClass);
        var target = criteriaInsertValues.getTarget();
        var attributes = List.copyOf(session.getMetamodel().entity(entityClass).getSingularAttributes());

        var action = onConflict.configure(
                onConflictBuilderFactory.create(entityClass)
        );


        criteriaInsertValues.setInsertionTargetPaths(
                attributes.stream().map(attr -> (Path<?>) target.get(attr)).toArray(Path<?>[]::new));
        criteriaInsertValues.values(criteriaBuilder.values(
                attributes.stream().map(attr -> criteriaBuilder.value(fieldValue(entity, attr)))
                        .toArray(Expression<?>[]::new)));

        onConflictExecutor.execute(criteriaInsertValues, action);
        return session.createMutationQuery(criteriaInsertValues).executeUpdate();
    }

    public int saveOnConflictDoNothing(T entity, String constraintName) {
        OnConflict<T> onConflict = builder -> builder.conflictOnConstraint(constraintName).doNothing();
        return saveOnConflict(entity, onConflict);
    }
}
