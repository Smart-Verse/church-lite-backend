package com.smartverse.churchlitebackend.repository.schedules;

import com.smartverse.churchlitebackend.entities.ScheduleSwapRequestEntity;
import com.smartverse.churchlitebackend.enums.ScheduleSwapStatus;
import com.smartverse.churchlitebackend.repositories.ScheduleSwapRequestRepository;
import org.springframework.context.annotation.Primary;
import org.springframework.data.jpa.repository.Query;
import java.util.List;
import java.util.UUID;

@Primary
public interface ScheduleSwaps extends ScheduleSwapRequestRepository {
    boolean existsByAssignmentIdAndStatusIn(UUID assignmentId, List<ScheduleSwapStatus> statuses);
    List<ScheduleSwapRequestEntity> findByAssignmentScheduleIdAndStatusIn(UUID scheduleId, List<ScheduleSwapStatus> statuses);

    @Query("""
            select swap from ScheduleSwapRequestEntity swap left join swap.targetMember target
            where swap.requesterMember.id = :memberId or target.id = :memberId
               or (swap.status = com.smartverse.churchlitebackend.enums.ScheduleSwapStatus.PENDING_LEADER
                   and swap.assignment.schedule.ministry.id in :managed)
            order by swap.createdAt desc
            """)
    List<ScheduleSwapRequestEntity> findVisible(UUID memberId, List<UUID> managed);
}
