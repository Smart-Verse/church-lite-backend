package com.smartverse.churchlitebackend.repository.socialstock;

import com.smartverse.churchlitebackend.entities.SocialStockBatchEntity;
import com.smartverse.churchlitebackend.repositories.SocialStockBatchRepository;
import org.springframework.context.annotation.Primary;
import org.springframework.data.jpa.repository.Query;

import java.util.List;
import java.util.UUID;

@Primary
public interface StockBatches extends SocialStockBatchRepository {
    @Query("""
            select b from SocialStockBatchEntity b where b.remainingQuantity > 0 and b.item.active = true
            order by b.expirationDate, b.receivedAt, b.id
            """)
    List<SocialStockBatchEntity> findAvailable();

    @Query("""
            select b from SocialStockBatchEntity b where b.item.id = :itemId and b.remainingQuantity > 0
            order by b.expirationDate, b.receivedAt, b.id
            """)
    List<SocialStockBatchEntity> findAvailableForItem(UUID itemId);
}
