package com.smartverse.churchlitebackend.repository.ministry;

import com.smartverse.churchlitebackend.dtos.MinistryLeaderOptionDTO;
import com.smartverse.churchlitebackend.entities.MinistryMemberEntity;
import com.smartverse.churchlitebackend.entities.MinistryEntity;
import com.smartverse.churchlitebackend.enums.MinistryMemberRole;
import com.smartverse.churchlitebackend.enums.TypePersonChurch;
import com.smartverse.churchlitebackend.repositories.MinistryMemberRepository;
import org.springframework.context.annotation.Primary;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.Query;

import java.util.List;
import java.util.Set;
import java.util.UUID;

@Primary
public interface MinistryMemberships extends MinistryMemberRepository {
    java.util.Optional<MinistryMemberEntity> findByMinistryIdAndPersonMemberId(UUID ministryId, UUID memberId);
    List<MinistryMemberEntity> findByPersonMemberIdAndActiveTrue(UUID memberId);

    @Query("""
            select link.ministry from MinistryMemberEntity link
            where link.personMember.accessUserHash = :accessId and link.role = :role
              and link.active = true and link.ministry.active = true
            order by link.ministry.name
            """)
    List<MinistryEntity> findLedMinistries(UUID accessId, MinistryMemberRole role);

    @Query("""
           select link from MinistryMemberEntity link
           join fetch link.personMember pm join fetch pm.person person
           where link.ministry.id = :ministryId
           order by lower(person.name), pm.id
           """)
    List<MinistryMemberEntity> findForMinistry(UUID ministryId);

    @Query("""
           select new com.smartverse.churchlitebackend.dtos.MinistryLeaderOptionDTO(pm.id, person.name)
           from PersonMemberEntity pm join pm.person person
           where pm.accessUserHash in :accessIds and person.type = :memberType
             and (:search = '' or locate(lower(:search), lower(person.name)) > 0)
           order by lower(person.name), pm.id
           """)
    List<MinistryLeaderOptionDTO> findEligibleLeaders(Set<UUID> accessIds, TypePersonChurch memberType,
                                                      String search, Pageable pageable);
}
