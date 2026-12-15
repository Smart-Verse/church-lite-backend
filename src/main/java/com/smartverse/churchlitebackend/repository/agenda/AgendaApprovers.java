package com.smartverse.churchlitebackend.repository.agenda;

import com.smartverse.churchlitebackend.entities.AgendaApproverEntity;
import com.smartverse.churchlitebackend.repositories.AgendaApproverRepository;
import org.springframework.context.annotation.Primary;
import org.springframework.data.jpa.repository.Query;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

@Primary
public interface AgendaApprovers extends AgendaApproverRepository {
    @Query("""
            select a from AgendaApproverEntity a where a.active = true
            and a.accessUserHash = a.personMember.accessUserHash
            """)
    List<AgendaApproverEntity> findCurrent();

    Optional<AgendaApproverEntity> findByPersonMemberId(UUID memberId);
}
