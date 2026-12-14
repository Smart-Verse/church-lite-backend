package com.smartverse.churchlitebackend.repository.socialstock;

import com.smartverse.churchlitebackend.entities.SocialBeneficiaryEntity;
import com.smartverse.churchlitebackend.repositories.SocialBeneficiaryRepository;
import jakarta.persistence.LockModeType;
import org.springframework.context.annotation.Primary;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;

import java.util.Optional;
import java.util.UUID;

@Primary
public interface StockBeneficiaries extends SocialBeneficiaryRepository {
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select b from SocialBeneficiaryEntity b where b.id = :id")
    Optional<SocialBeneficiaryEntity> lock(UUID id);

    Page<SocialBeneficiaryEntity> findByActiveTrueAndResponsibleNameContainingIgnoreCase(String name, Pageable pageable);
}
