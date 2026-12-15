package com.smartverse.churchlitebackend.repository.schedules;

import com.smartverse.churchlitebackend.entities.MinistryMemberSkillEntity;
import com.smartverse.churchlitebackend.repositories.MinistryMemberSkillRepository;
import org.springframework.context.annotation.Primary;
import java.util.List;
import java.util.UUID;

@Primary
public interface TeamSkills extends MinistryMemberSkillRepository {
    List<MinistryMemberSkillEntity> findByMinistryMemberId(UUID id);
    List<MinistryMemberSkillEntity> findByMinistryMemberMinistryId(UUID id);
}
