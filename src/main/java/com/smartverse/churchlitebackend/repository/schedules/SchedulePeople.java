package com.smartverse.churchlitebackend.repository.schedules;

import com.smartverse.churchlitebackend.entities.PersonMemberEntity;
import com.smartverse.churchlitebackend.enums.TypePersonChurch;
import com.smartverse.churchlitebackend.repositories.PersonMemberRepository;
import jakarta.persistence.LockModeType;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface SchedulePeople extends PersonMemberRepository {
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select p from PersonMemberEntity p where p.id = :id")
    Optional<PersonMemberEntity> lock(UUID id);

    Optional<PersonMemberEntity> findByAccessUserHash(UUID accessId);

    @Query("""
            select m from PersonMemberEntity m join fetch m.person p
            where p.type = :type and locate(lower(:search), lower(p.name)) > 0
            order by lower(p.name), m.id
            """)
    List<PersonMemberEntity> findCandidates(TypePersonChurch type, String search, Pageable pageable);
}
