package com.smartverse.churchlitebackend.repository.socialstock;

import com.smartverse.churchlitebackend.enums.TypePersonChurch;
import com.smartverse.churchlitebackend.repositories.PersonMemberRepository;
import org.springframework.context.annotation.Primary;
import org.springframework.data.jpa.repository.Query;

import java.util.List;
import java.util.UUID;

@Primary
public interface StockMembers extends PersonMemberRepository {
    @Query("select distinct m.accessUserHash from PersonMemberEntity m where m.accessUserHash is not null")
    List<UUID> findLinkedAccessIds();

    boolean existsByAccessUserHash(UUID accessUserHash);

    boolean existsByPerson_IdAndPerson_Type(UUID personId, TypePersonChurch type);
}
