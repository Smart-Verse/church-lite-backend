package com.smartverse.churchlitebackend.repository.schedules;

import com.smartverse.churchlitebackend.entities.MemberUnavailabilityEntity;
import com.smartverse.churchlitebackend.repositories.MemberUnavailabilityRepository;
import org.springframework.context.annotation.Primary;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

@Primary
public interface Unavailabilities extends MemberUnavailabilityRepository {
    List<MemberUnavailabilityEntity> findByPersonMemberIdOrderByStartDate(UUID id);
    List<MemberUnavailabilityEntity> findByPersonMemberIdAndStartDateLessThanEqualAndEndDateGreaterThanEqualOrderByStartDate(
            UUID id, LocalDate end, LocalDate start);
}
