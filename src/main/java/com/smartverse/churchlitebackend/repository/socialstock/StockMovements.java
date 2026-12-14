package com.smartverse.churchlitebackend.repository.socialstock;

import com.smartverse.churchlitebackend.entities.SocialStockMovementEntity;
import com.smartverse.churchlitebackend.enums.StockMovementType;
import com.smartverse.churchlitebackend.repositories.SocialStockMovementRepository;
import org.springframework.context.annotation.Primary;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.Query;

import java.time.LocalDate;
import java.util.UUID;

@Primary
public interface StockMovements extends SocialStockMovementRepository {
    @Query("""
           select m from SocialStockMovementEntity m left join m.beneficiary b
           where (:itemId is null or m.item.id = :itemId)
             and (:beneficiaryId is null or b.id = :beneficiaryId)
             and (:movementType is null or m.movementType = :movementType)
             and m.movementDate between :startDate and :endDate
             and (:search = ''
               or locate(lower(:search), lower(m.item.name)) > 0
               or locate(lower(:search), lower(b.responsibleName)) > 0
               or locate(lower(:search), lower(m.notes)) > 0)
           order by m.movementDate desc, m.id desc
           """)
    Page<SocialStockMovementEntity> search(UUID itemId, UUID beneficiaryId, StockMovementType movementType,
                                           LocalDate startDate, LocalDate endDate, String search, Pageable pageable);

    boolean existsByItem_Id(UUID itemId);

    boolean existsByBeneficiary_Id(UUID beneficiaryId);
}
