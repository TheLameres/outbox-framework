package io.txbox.payment.service.repository;

import jakarta.persistence.criteria.Expression;
import jakarta.persistence.criteria.Path;
import jakarta.persistence.metamodel.Attribute;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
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

    // Property access: значение берётся геттером; для field-access сущностей (@Id на поле)
    // метамодель отдаёт Field — резолвим геттер атрибута по конвенции get + Capitalized.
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
}
