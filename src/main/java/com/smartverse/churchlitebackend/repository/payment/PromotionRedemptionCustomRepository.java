package com.smartverse.churchlitebackend.repository.payment;
import com.smartverse.churchlitebackend.entities.PromotionRedemptionEntity;

import com.smartverse.churchlitebackend.repositories.PromotionRedemptionRepository;
import org.springframework.context.annotation.Primary;

import java.util.Optional;
import java.util.UUID;

@Primary
public interface PromotionRedemptionCustomRepository extends PromotionRedemptionRepository {
    Optional<PromotionRedemptionEntity> findByPromotionCodeIdAndTenant(UUID promotionCodeId, String tenant);

    long countByPromotionCodeId(UUID promotionCodeId);
}
