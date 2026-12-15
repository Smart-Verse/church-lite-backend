package com.smartverse.churchlitebackend.repository.agenda;

import com.smartverse.churchlitebackend.entities.PublicAgendaLinkEntity;
import com.smartverse.churchlitebackend.repositories.PublicAgendaLinkRepository;
import org.springframework.context.annotation.Primary;
import org.springframework.data.jpa.repository.Query;

import java.util.Optional;
import java.util.UUID;

@Primary
public interface AgendaLinks extends PublicAgendaLinkRepository {
    Optional<PublicAgendaLinkEntity> findByTenant(String tenant);

    Optional<PublicAgendaLinkEntity> findByTokenAndActiveTrue(UUID token);

    @Query(value = "select 1 from pg_advisory_xact_lock(hashtextextended(:tenant, 98742))", nativeQuery = true)
    int lockLink(String tenant);
}
