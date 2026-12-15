package com.smartverse.churchlitebackend.repository.schedules;

import com.smartverse.churchlitebackend.entities.ServiceScheduleAssignmentEntity;
import com.smartverse.churchlitebackend.repositories.ServiceScheduleAssignmentRepository;
import org.springframework.context.annotation.Primary;
import org.springframework.data.jpa.repository.Query;
import java.time.LocalDateTime;
import java.util.List;
import java.util.UUID;

@Primary
public interface ScheduleAssignments extends ServiceScheduleAssignmentRepository {
    List<ServiceScheduleAssignmentEntity> findByScheduleIdOrderByAssignedAt(UUID id);
    boolean existsByReplacesAssignmentId(UUID id);
    List<ServiceScheduleAssignmentEntity> findByPersonMemberIdOrderByAssignedAtDesc(UUID id);

    @Query("""
            select x from ServiceScheduleAssignmentEntity x join x.schedule s
            where s.appointment.id = :appointmentId
              and s.status <> com.smartverse.churchlitebackend.enums.ScheduleStatus.CANCELLED
              and x.confirmationStatus <> com.smartverse.churchlitebackend.enums.ScheduleConfirmationStatus.DECLINED
            order by x.personMember.id
            """)
    List<ServiceScheduleAssignmentEntity> findActiveForEvent(UUID appointmentId);

    @Query("""
            select x from ServiceScheduleAssignmentEntity x join x.schedule s join s.appointment a
            where x.personMember.id = :memberId
              and x.confirmationStatus <> com.smartverse.churchlitebackend.enums.ScheduleConfirmationStatus.DECLINED
              and s.status <> com.smartverse.churchlitebackend.enums.ScheduleStatus.CANCELLED
              and a.status = com.smartverse.churchlitebackend.enums.AppointmentStatus.SCHEDULED
              and a.approvalStatus = com.smartverse.churchlitebackend.enums.AppointmentApprovalStatus.APPROVED
              and a.initialDate < :end and a.finalDate > :start
            order by x.assignedAt
            """)
    List<ServiceScheduleAssignmentEntity> findConflicts(UUID memberId, LocalDateTime start, LocalDateTime end);

    @Query("""
            select max(a.initialDate) from ServiceScheduleAssignmentEntity x join x.schedule s join s.appointment a
            where x.personMember.id = :memberId and a.initialDate < :now
              and x.confirmationStatus = com.smartverse.churchlitebackend.enums.ScheduleConfirmationStatus.CONFIRMED
              and s.status = com.smartverse.churchlitebackend.enums.ScheduleStatus.PUBLISHED
              and a.status = com.smartverse.churchlitebackend.enums.AppointmentStatus.SCHEDULED
            """)
    LocalDateTime lastServed(UUID memberId, LocalDateTime now);
}
