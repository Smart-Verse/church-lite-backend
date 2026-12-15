package com.smartverse.churchlitebackend.repository.agenda;

import com.smartverse.churchlitebackend.entities.ChurchConfigurationEntity;
import com.smartverse.churchlitebackend.repositories.ChurchConfigurationRepository;
import jakarta.persistence.LockModeType;
import org.springframework.context.annotation.Primary;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;

import java.util.Optional;
import java.util.UUID;

@Primary
public interface AgendaChurches extends ChurchConfigurationRepository {
    Optional<ChurchConfigurationEntity> findFirstByOrderByIdAsc();

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select c from ChurchConfigurationEntity c where c.id = :id")
    Optional<ChurchConfigurationEntity> lock(UUID id);
}
