package com.smartverse.churchlitebackend.repository.schedules;

import com.smartverse.churchlitebackend.entities.MinistrySkillEntity;
import com.smartverse.churchlitebackend.repositories.MinistrySkillRepository;
import org.springframework.context.annotation.Primary;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

@Primary
public interface MinistrySkills extends MinistrySkillRepository {
    List<MinistrySkillEntity> findByMinistryIdOrderByName(UUID id);
    Optional<MinistrySkillEntity> findByIdAndMinistryId(UUID id, UUID ministryId);
}
