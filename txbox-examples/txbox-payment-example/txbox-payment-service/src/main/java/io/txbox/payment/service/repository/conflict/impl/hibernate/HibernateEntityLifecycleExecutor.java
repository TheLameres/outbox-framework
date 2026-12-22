package io.txbox.payment.service.repository.conflict.impl.hibernate;

import io.txbox.payment.service.repository.conflict.api.EntityLifecycleExecutor;
import jakarta.persistence.EntityManagerFactory;
import java.lang.reflect.Field;
import java.lang.reflect.Modifier;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;
import org.hibernate.engine.spi.SessionFactoryImplementor;
import org.hibernate.jpa.event.spi.CallbackRegistry;
import org.springframework.stereotype.Component;

@Component
public class HibernateEntityLifecycleExecutor implements EntityLifecycleExecutor {

    private final CallbackRegistry callbackRegistry;

    public HibernateEntityLifecycleExecutor(EntityManagerFactory entityManagerFactory) {
        this.callbackRegistry = entityManagerFactory.unwrap(SessionFactoryImplementor.class).getEventEngine().getCallbackRegistry();
    }

    @Override
    public void prePersist(Object entity) {
        // prePersist заполняет только отсутствующие значения (design.md, решение 7): аудитинг-листенер
        // на preCreate перезаписывает и непустые @CreatedDate/@LastModifiedDate, поэтому установленные
        // вызывающим значения снепшотим и возвращаем после колбэка.
        var preserved = snapshotNonNull(entity);
        callbackRegistry.preCreate(entity);
        preserved.forEach((field, previous) -> {
            try {
                if (!Objects.equals(field.get(entity), previous)) {
                    field.set(entity, previous);
                }
            } catch (IllegalAccessException e) {
                throw new IllegalStateException(
                        "Cannot restore field %s of %s".formatted(field.getName(), entity.getClass()), e);
            }
        });
    }

    private static Map<Field, Object> snapshotNonNull(Object entity) {
        var values = new LinkedHashMap<Field, Object>();
        for (var type = entity.getClass(); type != Object.class; type = type.getSuperclass()) {
            // Вложенный обход с IllegalAccessException внутри — стрим читается хуже.
            for (var field : type.getDeclaredFields()) {
                if (Modifier.isStatic(field.getModifiers())) {
                    continue;
                }
                try {
                    field.setAccessible(true);
                    var value = field.get(entity);
                    if (value != null) {
                        values.put(field, value);
                    }
                } catch (IllegalAccessException e) {
                    throw new IllegalStateException(
                            "Cannot read field %s of %s".formatted(field.getName(), entity.getClass()), e);
                }
            }
        }
        return values;
    }
}
