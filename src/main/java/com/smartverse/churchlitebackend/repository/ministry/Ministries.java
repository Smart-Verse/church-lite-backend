package com.smartverse.churchlitebackend.repository.ministry;

import com.smartverse.churchlitebackend.entities.MinistryEntity;
import com.smartverse.churchlitebackend.repositories.MinistryRepository;
import jakarta.persistence.LockModeType;
import org.springframework.context.annotation.Primary;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;

import java.util.Optional;
import java.util.UUID;

@Primary
public interface Ministries extends MinistryRepository {
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select m from MinistryEntity m where m.id = :id")
    Optional<MinistryEntity> lock(UUID id);
}
