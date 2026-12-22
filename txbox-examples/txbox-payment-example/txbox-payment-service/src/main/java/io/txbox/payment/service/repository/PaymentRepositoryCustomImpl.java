package io.txbox.payment.service.repository;

import com.somecompany.payment.domain.PaymentStatus;
import io.txbox.payment.service.domain.PaymentEntity;
import io.txbox.payment.service.domain.PaymentEntity_;
import jakarta.persistence.EntityManager;
import jakarta.persistence.criteria.Path;
import lombok.RequiredArgsConstructor;
import org.hibernate.Session;
import org.hibernate.query.criteria.HibernateCriteriaBuilder;
import org.hibernate.query.criteria.JpaCriteriaInsertValues;
import org.hibernate.query.criteria.JpaPath;
import org.hibernate.query.criteria.JpaValues;

@RequiredArgsConstructor
public class PaymentRepositoryCustomImpl implements PaymentRepositoryCustom {

    private final EntityManager entityManager;

    private static Path<?>[] getTargetPath(JpaCriteriaInsertValues<PaymentEntity> criteriaInsertValues) {
        var target = criteriaInsertValues.getTarget();
        return new JpaPath<?>[]{
                target.get(PaymentEntity_.id),
                target.get(PaymentEntity_.clientId),
                target.get(PaymentEntity_.idempotencyKey),
                target.get(PaymentEntity_.requestHash),
                target.get(PaymentEntity_.sourceAccountId),
                target.get(PaymentEntity_.recipientReference),
                target.get(PaymentEntity_.amount),
                target.get(PaymentEntity_.currency),
                target.get(PaymentEntity_.status),
                target.get(PaymentEntity_.createdAt),
                target.get(PaymentEntity_.updatedAt),
        };
    }

    private static JpaValues getValues(PaymentEntity paymentEntity,
                                       HibernateCriteriaBuilder criteriaBuilder) {
        return criteriaBuilder.values(
                criteriaBuilder.value(paymentEntity.getId()),
                criteriaBuilder.value(paymentEntity.getClientId()),
                criteriaBuilder.value(paymentEntity.getIdempotencyKey()),
                criteriaBuilder.value(paymentEntity.getRequestHash()),
                criteriaBuilder.value(paymentEntity.getSourceAccountId()),
                criteriaBuilder.value(paymentEntity.getRecipientReference()),
                criteriaBuilder.value(paymentEntity.getAmount()),
                criteriaBuilder.value(paymentEntity.getCurrency()),
                criteriaBuilder.value(PaymentStatus.CREATED),
                criteriaBuilder.value(paymentEntity.getCreatedAt()),
                criteriaBuilder.value(paymentEntity.getUpdatedAt())
        );
    }

    /**
     * Вставляет payment с ON CONFLICT DO NOTHING по uk_payment_client_idempotency.
     *
     * <p>Предусловие: {@code id}, {@code createdAt}, {@code updatedAt} у сущности заполнены вызывающим —
     * criteria-insert обходит {@code @GeneratedValue} и аудитинг-листенеры.
     *
     * @return 1 — вставлено; 0 — конфликт: платёж с тем же (client_id, idempotency_key) уже есть.
     */
    public int saveOnConflictDoNothing(PaymentEntity paymentEntity) {
        var session = entityManager.unwrap(Session.class);
        var criteriaBuilder = session.getCriteriaBuilder();
        var criteriaInsertValues = criteriaBuilder.createCriteriaInsertValues(PaymentEntity.class);

        criteriaInsertValues.setInsertionTargetPaths(getTargetPath(criteriaInsertValues));

        criteriaInsertValues.values(getValues(paymentEntity, criteriaBuilder))
                .onConflict(
                        criteriaInsertValues.createConflictClause()
                                .conflictOnConstraint("uk_payment_client_idempotency")
                                .onConflictDoNothing()
                );
        return session.createMutationQuery(criteriaInsertValues).executeUpdate();
    }
}
