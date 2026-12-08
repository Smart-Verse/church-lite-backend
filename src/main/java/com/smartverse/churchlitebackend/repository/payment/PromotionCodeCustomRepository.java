package com.smartverse.churchlitebackend.repository.payment;

import com.smartverse.churchlitebackend.entities.PromotionCodeEntity;
import com.smartverse.churchlitebackend.repositories.PromotionCodeRepository;
import jakarta.persistence.LockModeType;
import org.springframework.context.annotation.Primary;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;

import java.util.Optional;

@Primary
public interface PromotionCodeCustomRepository extends PromotionCodeRepository {
    @Query("select p from PromotionCodeEntity p where upper(p.code) = :code")
    Optional<PromotionCodeEntity> findByCode(String code);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select p from PromotionCodeEntity p where upper(p.code) = :code")
    Optional<PromotionCodeEntity> lockByCode(String code);
}
