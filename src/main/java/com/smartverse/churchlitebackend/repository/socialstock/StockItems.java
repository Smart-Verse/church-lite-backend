package com.smartverse.churchlitebackend.repository.socialstock;

import com.smartverse.churchlitebackend.entities.SocialStockItemEntity;
import com.smartverse.churchlitebackend.repositories.SocialStockItemRepository;
import jakarta.persistence.LockModeType;
import org.springframework.context.annotation.Primary;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

@Primary
public interface StockItems extends SocialStockItemRepository {
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select i from SocialStockItemEntity i where i.id = :id")
    Optional<SocialStockItemEntity> lock(UUID id);

    List<SocialStockItemEntity> findAllByActiveTrueOrderByNameAsc();

    @Query("""
           select i from SocialStockItemEntity i where i.active = true and i.publishToSocialWhenLow = true
           and i.currentQuantity <= i.minimumQuantity order by i.name, i.id
           """)
    List<SocialStockItemEntity> findNeeds();
}
