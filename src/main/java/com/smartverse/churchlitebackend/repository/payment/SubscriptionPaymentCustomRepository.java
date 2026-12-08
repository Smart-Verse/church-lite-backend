package com.smartverse.churchlitebackend.repository.payment;

import com.smartverse.churchlitebackend.entities.SubscriptionPaymentEntity;
import com.smartverse.churchlitebackend.enums.BillingCycle;
import com.smartverse.churchlitebackend.enums.PaymentStatus;
import com.smartverse.churchlitebackend.repositories.SubscriptionPaymentRepository;
import org.springframework.context.annotation.Primary;
import org.springframework.stereotype.Repository;
import org.springframework.data.jpa.repository.Query;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

@Primary
@Repository
public interface SubscriptionPaymentCustomRepository extends SubscriptionPaymentRepository {
    @Query(value = "select 1 from pg_advisory_xact_lock(hashtextextended(lower(:tenant), 24705))",
            nativeQuery = true)
    int lockTenant(String tenant);

    @Query("""
            select p from SubscriptionPaymentEntity p
            where p.tenant = :tenant and p.planCode = :planCode and p.billingCycle = :cycle
              and p.status = :status and p.amountCents = :amountCents
              and not exists (select r.id from PromotionRedemptionEntity r where r.paymentId = p.id)
            order by p.createdAt desc
            limit 1
            """)
    Optional<SubscriptionPaymentEntity> findPendingWithoutPromotion(
            String tenant, String planCode, BillingCycle cycle, PaymentStatus status, int amountCents);

    @Query("select p.tenant from SubscriptionPaymentEntity p where p.id = :id")
    Optional<String> findTenantById(UUID id);

    List<SubscriptionPaymentEntity> findAllByTenantOrderByCreatedAtDesc(String tenant);

    List<SubscriptionPaymentEntity> findAllByTenantAndStatusOrderByCoverageEndAtDesc(
            String tenant, PaymentStatus status);
}
