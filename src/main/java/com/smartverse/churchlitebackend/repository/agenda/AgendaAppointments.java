package com.smartverse.churchlitebackend.repository.agenda;

import com.smartverse.churchlitebackend.entities.AppointmentsEntity;
import com.smartverse.churchlitebackend.enums.AppointmentApprovalStatus;
import com.smartverse.churchlitebackend.enums.AppointmentStatus;
import com.smartverse.churchlitebackend.repositories.AppointmentsRepository;
import org.springframework.context.annotation.Primary;
import org.springframework.data.jpa.repository.Query;

import java.time.LocalDateTime;
import java.util.List;
import java.util.UUID;

@Primary
public interface AgendaAppointments extends AppointmentsRepository {
    @Query("""
            select a from AppointmentsEntity a
            where a.status = :status and a.approvalStatus = :approval and a.initialDate < :end and a.finalDate > :start
            order by a.initialDate, a.id
            """)
    List<AppointmentsEntity> overlapping(LocalDateTime start, LocalDateTime end, AppointmentStatus status,
                                         AppointmentApprovalStatus approval);

    boolean existsByMinistryId(UUID ministryId);

    List<AppointmentsEntity> findByRecurrenceGroupIdOrderByInitialDate(UUID recurrenceGroupId);

    List<AppointmentsEntity> findByStatusAndApprovalStatusOrderByInitialDate(
            AppointmentStatus status, AppointmentApprovalStatus approval);

    List<AppointmentsEntity> findByRequestedByAccessIdOrderByInitialDateDesc(UUID accessId);

    @Query(value = "select 1 from pg_advisory_xact_lock(hashtextextended(current_schema(), 98741))", nativeQuery = true)
    int lockCalendar();
}
