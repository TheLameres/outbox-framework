package io.txbox.payment.service.repository;

import jakarta.persistence.criteria.Expression;
import jakarta.persistence.criteria.Path;
import jakarta.persistence.metamodel.Attribute;
import java.lang.reflect.Field;
import java.util.List;
import org.hibernate.Session;
import org.hibernate.query.criteria.JpaCriteriaInsertValues;

/**
 * Обобщённая идемпотентная вставка сущности: criteria-insert с {@code ON CONFLICT DO NOTHING}
 * по именованному constraint.
 *
 * <p>Предусловие: {@code id}, {@code createdAt}, {@code updatedAt} у сущности заполнены вызывающим —
 * criteria-insert обходит {@code @GeneratedValue} и аудитинг-листенеры.
 *
 * @return 1 — вставлено; 0 — конфликт по constraint, существующая строка не изменена.
 */
public final class CriteriaInsertOnConflict {

    private CriteriaInsertOnConflict() {
    }

    public static <T> int saveOnConflictDoNothing(Session session, T entity, String constraintName) {
        @SuppressWarnings("unchecked")
        var entityClass = (Class<T>) entity.getClass();
        var criteriaBuilder = session.getCriteriaBuilder();
        var criteriaInsertValues = criteriaBuilder.createCriteriaInsertValues(entityClass);
        var target = criteriaInsertValues.getTarget();
        var attributes = List.copyOf(session.getMetamodel().entity(entityClass).getSingularAttributes());
        criteriaInsertValues.setInsertionTargetPaths(
                attributes.stream().map(attr -> (Path<?>) target.get(attr)).toArray(Path<?>[]::new));
        criteriaInsertValues.values(criteriaBuilder.values(
                        attributes.stream().map(attr -> criteriaBuilder.value(fieldValue(entity, attr)))
                                .toArray(Expression<?>[]::new)))
                .onConflict(criteriaInsertValues.createConflictClause()
                        .conflictOnConstraint(constraintName)
                        .onConflictDoNothing());
        return session.createMutationQuery(criteriaInsertValues).executeUpdate();
    }

    // shortcut: только field access (сущности проекта все такие); при появлении property-access сущности обрабатывать Method через getJavaMember.
    private static Object fieldValue(Object entity, Attribute<?, ?> attribute) {
        try {
            var field = (Field) attribute.getJavaMember();
            field.setAccessible(true);
            return field.get(entity);
        } catch (IllegalAccessException e) {
            throw new IllegalStateException(
                    "Cannot read attribute %s of %s".formatted(attribute.getName(), entity.getClass()), e);
        }
    }
}
