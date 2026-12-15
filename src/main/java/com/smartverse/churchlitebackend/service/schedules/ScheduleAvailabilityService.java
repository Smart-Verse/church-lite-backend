package com.smartverse.churchlitebackend.service.schedules;

import com.smartverse.churchlitebackend.authorization.exception.ServiceException;
import com.smartverse.churchlitebackend.dtos.ScheduleCandidateDTO;
import com.smartverse.churchlitebackend.dtos.ScheduleConflictDTO;
import com.smartverse.churchlitebackend.entities.AppointmentsEntity;
import com.smartverse.churchlitebackend.entities.MinistryMemberEntity;
import com.smartverse.churchlitebackend.entities.ServiceScheduleAssignmentEntity;
import com.smartverse.churchlitebackend.enums.ScheduleAvailability;
import com.smartverse.churchlitebackend.repository.schedules.ScheduleAssignments;
import com.smartverse.churchlitebackend.repository.schedules.Unavailabilities;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Objects;
import java.util.UUID;

@Component
public class ScheduleAvailabilityService {
    private final ScheduleAssignments assignments;
    private final Unavailabilities unavailable;
    private final MinistryTeamService team;

    public ScheduleAvailabilityService(ScheduleAssignments assignments, Unavailabilities unavailable, MinistryTeamService team) {
        this.assignments = assignments;
        this.unavailable = unavailable;
        this.team = team;
    }

    public List<ScheduleCandidateDTO> candidates(AppointmentsEntity event, UUID ministry, UUID skillId, UUID excludeMember) {
        if (skillId != null) team.requireSkill(ministry, skillId);
        return team.activeTeam(ministry).stream().filter(link -> !link.getPersonMember().getId().equals(excludeMember))
                .map(link -> candidate(event, link, skillId)).filter(Objects::nonNull).toList();
    }

    private ScheduleCandidateDTO candidate(AppointmentsEntity event, MinistryMemberEntity link, UUID skillId) {
        var skills = team.skillIds(link);
        if (skillId != null && !skills.contains(skillId)) return null;
        var member = link.getPersonMember();
        var blocked = check(member.getId(), event, null);
        var person = member.getPerson();
        var availability = blocked == null ? ScheduleAvailability.AVAILABLE : blocked.type();
        return new ScheduleCandidateDTO(member.getId(), person.getName(), person.getImage(), skills, availability,
                blocked == null ? null : blocked.conflict(), blocked == null ? null : blocked.reason(),
                assignments.lastServed(member.getId(), LocalDateTime.now()));
    }

    public void requireAvailable(UUID memberId, AppointmentsEntity event, UUID ignoreAssignment) {
        var blocked = check(memberId, event, ignoreAssignment);
        if (blocked == null) return;
        if (blocked.conflict() != null) throw new ScheduleConflictException(blocked.conflict());
        throw new ServiceException(HttpStatus.CONFLICT, "schedule_member_unavailable");
    }

    private Block check(UUID memberId, AppointmentsEntity event, UUID ignoreAssignment) {
        var conflict = assignments.findConflicts(memberId, event.getInitialDate(), event.getFinalDate()).stream()
                .filter(item -> !item.getId().equals(ignoreAssignment)).findFirst();
        if (conflict.isPresent()) return new Block(ScheduleAvailability.CONFLICT_ASSIGNED, conflict(conflict.get()), null);
        return unavailable.findByPersonMemberIdAndStartDateLessThanEqualAndEndDateGreaterThanEqualOrderByStartDate(
                memberId, event.getFinalDate().minusNanos(1).toLocalDate(), event.getInitialDate().toLocalDate()).stream()
                .findFirst().map(item -> new Block(ScheduleAvailability.UNAVAILABLE, null, item.getReason())).orElse(null);
    }

    private static ScheduleConflictDTO conflict(ServiceScheduleAssignmentEntity item) {
        var schedule = item.getSchedule();
        var event = schedule.getAppointment();
        var skill = item.getMinistrySkill();
        return new ScheduleConflictDTO(item.getId(), schedule.getMinistry().getName(),
                skill == null ? null : skill.getName(), event.isPublicEvent() ? event.getEventsType().getName() : null,
                event.getInitialDate(), event.getFinalDate(), item.getAssignedAt());
    }

    private record Block(ScheduleAvailability type, ScheduleConflictDTO conflict, String reason) {}
}
