package com.smartverse.churchlitebackend.repository.socialstock;

import com.smartverse.churchlitebackend.entities.SocialStockOutboxEntity;
import com.smartverse.churchlitebackend.repositories.SocialStockOutboxRepository;
import org.springframework.context.annotation.Primary;
import org.springframework.data.jpa.repository.Query;

import java.util.Optional;

@Primary
public interface StockOutbox extends SocialStockOutboxRepository {
    @Query(value = """
            select * from social_stock_outbox order by occurred_at, id limit 1 for update skip locked
            """, nativeQuery = true)
    Optional<SocialStockOutboxEntity> lockNext();
}
