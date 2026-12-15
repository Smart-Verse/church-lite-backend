package com.smartverse.churchlitebackend.repository.notification;

import com.smartverse.churchlitebackend.entities.NotificationEntity;
import com.smartverse.churchlitebackend.repositories.NotificationRepository;
import org.springframework.context.annotation.Primary;
import org.springframework.data.jpa.repository.Query;

import java.util.List;
import java.util.UUID;

@Primary
public interface NotificationCustomRepository extends NotificationRepository {
    List<NotificationEntity> findAllByRecipientIdOrderByCreatedAtDesc(UUID recipientId);
    List<NotificationEntity> findAllByRecipientIdAndReadAtIsNullOrderByCreatedAtDesc(UUID recipientId);
    @Query("""
            select n from NotificationEntity n left join n.recipient recipient
            where (n.recipientAccessId = :accessId or (:staff = true and recipient.hash = :accessId))
              and (:unreadOnly = false or n.readAt is null)
            order by n.createdAt desc
            """)
    List<NotificationEntity> findVisible(UUID accessId, boolean staff, boolean unreadOnly);

    boolean existsByDeduplicationKey(String deduplicationKey);
    long countByRecipientIdAndReadAtIsNull(UUID recipientId);
}
