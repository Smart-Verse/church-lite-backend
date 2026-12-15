package com.smartverse.churchlitebackend.repository.schedules;

import com.smartverse.churchlitebackend.entities.ServiceScheduleEntity;
import com.smartverse.churchlitebackend.repositories.ServiceScheduleRepository;
import jakarta.persistence.LockModeType;
import org.springframework.context.annotation.Primary;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

@Primary
public interface Schedules extends ServiceScheduleRepository {
    Optional<ServiceScheduleEntity> findByAppointmentIdAndMinistryId(UUID appointmentId, UUID ministryId);
    boolean existsByAppointmentId(UUID appointmentId);
    boolean existsByMinistryId(UUID ministryId);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select s from ServiceScheduleEntity s where s.id = :id")
    Optional<ServiceScheduleEntity> lock(UUID id);

    @Query("""
            select s from ServiceScheduleEntity s join fetch s.appointment a join fetch s.ministry
            where a.initialDate < :end and a.finalDate > :start
              and a.status = com.smartverse.churchlitebackend.enums.AppointmentStatus.SCHEDULED
              and a.approvalStatus = com.smartverse.churchlitebackend.enums.AppointmentApprovalStatus.APPROVED
            order by a.initialDate, s.ministry.name
            """)
    List<ServiceScheduleEntity> findInRange(LocalDateTime start, LocalDateTime end);
}
