package com.smartverse.churchlitebackend.service.schedules;

import com.smartverse.churchlitebackend.authorization.exception.ServiceException;
import com.smartverse.churchlitebackend.config.context.RequestUserContext;
import com.smartverse.churchlitebackend.dtos.*;
import com.smartverse.churchlitebackend.entities.*;
import com.smartverse.churchlitebackend.enums.*;
import com.smartverse.churchlitebackend.repository.agenda.AgendaAppointments;
import com.smartverse.churchlitebackend.repository.schedules.*;
import com.smartverse.churchlitebackend.service.agenda.AgendaAccess;
import com.smartverse.churchlitebackend.service.agenda.AgendaCalendar;
import com.smartverse.churchlitebackend.service.notification.NotificationBusinessService;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.time.format.DateTimeParseException;
import java.util.*;
import java.util.stream.Collectors;

import static com.smartverse.churchlitebackend.service.schedules.MinistryTeamService.invalid;
import static com.smartverse.churchlitebackend.service.schedules.MinistryTeamService.text;

@Service
public class ScheduleBusinessService {
    static final List<ScheduleSwapStatus> OPEN_SWAPS = List.of(ScheduleSwapStatus.PENDING_PEER, ScheduleSwapStatus.PENDING_LEADER);
    private final Schedules schedules;
    private final ScheduleAssignments assignments;
    private final ScheduleSwaps swaps;
    private final SchedulePeople people;
    private final Unavailabilities unavailable;
    private final AgendaAppointments appointments;
    private final AgendaCalendar calendar;
    private final AgendaAccess access;
    private final MinistryTeamService team;
    private final ScheduleAvailabilityService availability;
    private final NotificationBusinessService notifications;

    public ScheduleBusinessService(Schedules schedules, ScheduleAssignments assignments, ScheduleSwaps swaps,
                                   SchedulePeople people, Unavailabilities unavailable, AgendaAppointments appointments,
                                   AgendaCalendar calendar, AgendaAccess access, MinistryTeamService team,
                                   ScheduleAvailabilityService availability, NotificationBusinessService notifications) {
        this.schedules = schedules;
        this.assignments = assignments;
        this.swaps = swaps;
        this.people = people;
        this.unavailable = unavailable;
        this.appointments = appointments;
        this.calendar = calendar;
        this.access = access;
        this.team = team;
        this.availability = availability;
        this.notifications = notifications;
    }

    public record Board(List<AgendaEventDTO> events, List<ServiceScheduleViewDTO> schedules) {}

    @Transactional(readOnly = true)
    public Board list(UUID ministryId, LocalDate start, LocalDate end) {
        team.requireManager(ministryId);
        var events = calendar.approved(start, end, null, false).stream().filter(event -> canUse(event, ministryId)).toList();
        var eventIds = events.stream().map(AppointmentsEntity::getId).collect(Collectors.toSet());
        var rows = schedules.findInRange(start.atStartOfDay(), end.plusDays(1).atStartOfDay()).stream()
                .filter(item -> item.getMinistry().getId().equals(ministryId) && eventIds.contains(item.getAppointment().getId()))
                .map(item -> view(item, true)).toList();
        return new Board(events.stream().map(AgendaCalendar::view).toList(), rows);
    }

    @Transactional(readOnly = true)
    public List<ServiceScheduleViewDTO> cross(LocalDate start, LocalDate end, UUID ministry, UUID person) {
        access.requireMemberProfileLink();
        if (!team.isAdministrator() && access.ledMinistries().isEmpty()) throw AgendaAccess.denied();
        if (start == null || end == null || end.isBefore(start) || start.plusDays(366).isBefore(end)) {
            throw invalid("agenda_range_invalid");
        }
        return schedules.findInRange(start.atStartOfDay(), end.plusDays(1).atStartOfDay()).stream()
                .filter(item -> ministry == null || item.getMinistry().getId().equals(ministry))
                .filter(item -> canUse(item.getAppointment(), item.getMinistry().getId()))
                .filter(item -> item.getStatus() != ScheduleStatus.CANCELLED)
                .filter(item -> item.getStatus() == ScheduleStatus.PUBLISHED || team.canManage(item.getMinistry().getId()))
                .map(item -> view(item, team.canManage(item.getMinistry().getId())))
                .filter(item -> person == null || item.assignments.stream().anyMatch(member -> person.equals(member.memberId)))
                .toList();
    }

    @Transactional
    public ServiceScheduleViewDTO save(UUID appointmentId, UUID ministryId, String arrivalTime, String notes) {
        team.requireManager(ministryId);
        appointments.lockCalendar();
        var event = requireEvent(appointmentId);
        if (!canUse(event, ministryId)) throw AgendaAccess.denied();
        var ministry = team.activeMinistry(ministryId);
        var schedule = schedules.findByAppointmentIdAndMinistryId(appointmentId, ministryId).orElseGet(ServiceScheduleEntity::new);
        if (schedule.getId() == null) {
            schedule.setStatus(ScheduleStatus.DRAFT);
            schedule.setCreatedByAccessId(RequestUserContext.getRequired());
        }
        if (schedule.getStatus() == ScheduleStatus.CANCELLED) throw invalid("schedule_cancelled");
        schedule.setAppointment(event);
        schedule.setMinistry(ministry);
        schedule.setArrivalTime(parseArrival(arrivalTime));
        schedule.setNotes(text(notes, 1000, "schedule_notes_invalid"));
        return view(schedules.save(schedule), true);
    }

    @Transactional
    public ServiceScheduleViewDTO publish(UUID id) {
        appointments.lockCalendar();
        var schedule = lockManaged(id);
        ensureOpen(schedule);
        if (schedule.getStatus() == ScheduleStatus.PUBLISHED) return view(schedule, true);
        var rows = assignments.findByScheduleIdOrderByAssignedAt(id);
        if (rows.isEmpty()) throw invalid("schedule_empty");
        for (var row : rows.stream().sorted(Comparator.comparing(item -> item.getPersonMember().getId())).toList()) {
            var member = lockMember(row.getPersonMember().getId());
            var link = team.activeMembership(schedule.getMinistry().getId(), member.getId());
            validateSkill(schedule, link, row.getMinistrySkill() == null ? null : row.getMinistrySkill().getId());
            availability.requireAvailable(member.getId(), schedule.getAppointment(), row.getId());
        }
        schedule.setStatus(ScheduleStatus.PUBLISHED);
        schedule.setPublishedAt(LocalDateTime.now());
        rows.forEach(this::notifyAssigned);
        return view(schedule, true);
    }

    @Transactional
    public ServiceScheduleViewDTO cancel(UUID id) {
        appointments.lockCalendar();
        var schedule = lockManaged(id);
        schedule.setStatus(ScheduleStatus.CANCELLED);
        swaps.findByAssignmentScheduleIdAndStatusIn(id, OPEN_SWAPS)
                .forEach(swap -> swap.setStatus(ScheduleSwapStatus.CANCELLED));
        return view(schedule, true);
    }

    @Transactional(readOnly = true)
    public List<ScheduleCandidateDTO> eligible(UUID appointmentId, UUID ministryId, UUID skillId) {
        team.requireManager(ministryId);
        var event = requireEvent(appointmentId);
        if (!canUse(event, ministryId)) throw AgendaAccess.denied();
        return availability.candidates(event, ministryId, skillId, null);
    }

    @Transactional
    public ScheduleAssignmentViewDTO assign(UUID scheduleId, UUID memberId, UUID skillId, UUID replacesAssignmentId) {
        appointments.lockCalendar();
        var schedule = lockManaged(scheduleId);
        ensureOpen(schedule);
        var member = lockMember(memberId);
        var link = team.activeMembership(schedule.getMinistry().getId(), memberId);
        if (replacesAssignmentId != null) {
            var declined = assignment(replacesAssignmentId);
            if (!scheduleId.equals(declined.getSchedule().getId()) || declined.getConfirmationStatus() != ScheduleConfirmationStatus.DECLINED
                    || assignments.existsByReplacesAssignmentId(replacesAssignmentId)) {
                throw new ServiceException(HttpStatus.CONFLICT, "schedule_replacement_invalid");
            }
            skillId = declined.getMinistrySkill() == null ? null : declined.getMinistrySkill().getId();
        }
        var skill = validateSkill(schedule, link, skillId);
        availability.requireAvailable(memberId, schedule.getAppointment(), null);
        var assignment = new ServiceScheduleAssignmentEntity();
        assignment.setSchedule(schedule);
        assignment.setPersonMember(member);
        assignment.setMinistrySkill(skill);
        assignment.setReplacesAssignmentId(replacesAssignmentId);
        assignment.setConfirmationStatus(ScheduleConfirmationStatus.PENDING);
        assignment.setAssignedByAccessId(RequestUserContext.getRequired());
        assignment.setAssignedAt(LocalDateTime.now());
        var saved = assignments.save(assignment);
        if (schedule.getStatus() == ScheduleStatus.PUBLISHED) notifyAssigned(saved);
        return ScheduleViews.assignment(saved, true);
    }

    @Transactional
    public boolean remove(UUID id) {
        appointments.lockCalendar();
        var item = assignment(id);
        lockManaged(item.getSchedule().getId());
        lockMember(item.getPersonMember().getId());
        assignments.delete(item);
        return true;
    }

    @Transactional(readOnly = true)
    public List<ServiceScheduleViewDTO> mySchedules() {
        var member = people.findByAccessUserHash(RequestUserContext.getRequired()).orElse(null);
        if (member == null) {
            if (team.isAdministrator()) return List.of();
            throw AgendaAccess.denied();
        }
        return assignments.findByPersonMemberIdOrderByAssignedAtDesc(member.getId()).stream()
                .filter(item -> publishedActive(item.getSchedule()))
                .collect(Collectors.groupingBy(ServiceScheduleAssignmentEntity::getSchedule, LinkedHashMap::new, Collectors.toList()))
                .entrySet().stream().map(item -> ScheduleViews.schedule(item.getKey(), item.getValue(), true))
                .sorted(Comparator.comparing(item -> item.event.initialDate)).toList();
    }

    @Transactional
    public ScheduleAssignmentViewDTO respond(UUID assignmentId, ScheduleConfirmationStatus status, String reason) {
        if (status != ScheduleConfirmationStatus.CONFIRMED && status != ScheduleConfirmationStatus.DECLINED) {
            throw invalid("schedule_response_invalid");
        }
        var note = text(reason, 500, "schedule_reason_invalid");
        if (status == ScheduleConfirmationStatus.DECLINED && note == null) throw invalid("schedule_decline_required");
        appointments.lockCalendar();
        var item = assignment(assignmentId);
        requireOwnAvailable(item);
        lockMember(item.getPersonMember().getId());
        if (item.getConfirmationStatus() == status) return ScheduleViews.assignment(item, true);
        if (item.getConfirmationStatus() != ScheduleConfirmationStatus.PENDING
                && !(item.getConfirmationStatus() == ScheduleConfirmationStatus.CONFIRMED
                     && status == ScheduleConfirmationStatus.DECLINED)) throw invalid("schedule_response_invalid");
        item.setConfirmationStatus(status);
        item.setRespondedAt(LocalDateTime.now());
        item.setDeclineReason(status == ScheduleConfirmationStatus.DECLINED ? note : null);
        boolean accepted = status == ScheduleConfirmationStatus.CONFIRMED;
        notifyLeaders(item, accepted ? NotificationType.SCHEDULE_CONFIRMED : NotificationType.SCHEDULE_DECLINED,
                accepted ? "Presença confirmada" : "Escala recusada", item.getId());
        return ScheduleViews.assignment(item, true);
    }

    @Transactional(readOnly = true)
    public List<UnavailabilityViewDTO> unavailabilities() {
        return unavailable.findByPersonMemberIdOrderByStartDate(access.member().getId()).stream()
                .map(ScheduleBusinessService::unavailabilityView).toList();
    }

    @Transactional
    public UnavailabilityViewDTO saveUnavailability(UUID id, LocalDate start, LocalDate end, String reason) {
        if (start == null || end == null || end.isBefore(start)) throw invalid("schedule_unavailability_dates");
        var member = lockMember(access.member().getId());
        var row = id == null ? new MemberUnavailabilityEntity() : requireUnavailability(id, member.getId());
        row.setPersonMember(member);
        row.setStartDate(start);
        row.setEndDate(end);
        row.setReason(text(reason, 500, "schedule_reason_invalid"));
        if (row.getCreatedAt() == null) row.setCreatedAt(LocalDateTime.now());
        return unavailabilityView(unavailable.save(row));
    }

    @Transactional
    public boolean deleteUnavailability(UUID id) {
        var member = lockMember(access.member().getId());
        unavailable.delete(requireUnavailability(id, member.getId()));
        return true;
    }

    void notifyLeaders(ServiceScheduleAssignmentEntity assignment, NotificationType type, String title, UUID reference) {
        team.activeTeam(assignment.getSchedule().getMinistry().getId()).stream()
                .filter(link -> link.getRole() == MinistryMemberRole.LEADER)
                .map(link -> link.getPersonMember().getAccessUserHash()).filter(Objects::nonNull).distinct()
                .forEach(id -> notify(id, assignment, type, title, reference));
    }

    void notify(UUID recipient, ServiceScheduleAssignmentEntity assignment, NotificationType type, String title, UUID reference) {
        notifications.createForAccess(recipient, type, title, assignment.getSchedule().getAppointment().getEventsType().getName(),
                "SCHEDULE", reference, "/member/schedules", type + ":" + reference + ":" + recipient);
    }

    ServiceScheduleAssignmentEntity assignment(UUID id) {
        if (id == null) throw invalid("schedule_assignment_not_found");
        return assignments.findById(id).orElseThrow(() -> invalid("schedule_assignment_not_found"));
    }

    PersonMemberEntity lockMember(UUID id) {
        if (id == null) throw invalid("team_member_invalid");
        return people.lock(id).orElseThrow(() -> invalid("team_member_invalid"));
    }

    void requireOwnAvailable(ServiceScheduleAssignmentEntity item) {
        if (!RequestUserContext.getRequired().equals(item.getPersonMember().getAccessUserHash())) throw AgendaAccess.denied();
        requireFuturePublished(item.getSchedule());
    }

    void requireFuturePublished(ServiceScheduleEntity schedule) {
        if (!publishedActive(schedule) || !schedule.getAppointment().getInitialDate().isAfter(LocalDateTime.now())) {
            throw invalid("schedule_not_available");
        }
    }

    private ServiceScheduleViewDTO view(ServiceScheduleEntity schedule, boolean includePrivateNotes) {
        return ScheduleViews.schedule(schedule, assignments.findByScheduleIdOrderByAssignedAt(schedule.getId()), includePrivateNotes);
    }

    private AppointmentsEntity requireEvent(UUID id) {
        if (id == null) throw invalid("agenda_event_not_found");
        return appointments.findById(id).filter(ScheduleBusinessService::approvedEvent)
                .orElseThrow(() -> invalid("schedule_event_not_approved"));
    }

    private boolean canUse(AppointmentsEntity event, UUID ministryId) {
        return team.isAdministrator() || event.isPublicEvent() || event.getMinistry() != null
                && event.getMinistry().getId().equals(ministryId) && access.leads(ministryId);
    }

    private ServiceScheduleEntity lockManaged(UUID id) {
        if (id == null) throw invalid("schedule_not_found");
        var schedule = schedules.lock(id).orElseThrow(() -> invalid("schedule_not_found"));
        team.requireManager(schedule.getMinistry().getId());
        return schedule;
    }

    private void notifyAssigned(ServiceScheduleAssignmentEntity item) {
        notify(item.getPersonMember().getAccessUserHash(), item, NotificationType.SCHEDULE_ASSIGNED, "Você foi escalado", item.getId());
    }

    MinistrySkillEntity validateSkill(ServiceScheduleEntity schedule, MinistryMemberEntity link, UUID skillId) {
        if (skillId == null) return null;
        if (!team.skillIds(link).contains(skillId)) throw invalid("schedule_skill_required");
        return team.requireSkill(schedule.getMinistry().getId(), skillId);
    }

    private MemberUnavailabilityEntity requireUnavailability(UUID id, UUID memberId) {
        if (id == null) throw invalid("schedule_unavailability_not_found");
        return unavailable.findById(id).filter(row -> memberId.equals(row.getPersonMember().getId()))
                .orElseThrow(() -> new ServiceException(HttpStatus.NOT_FOUND, "schedule_unavailability_not_found"));
    }

    private static UnavailabilityViewDTO unavailabilityView(MemberUnavailabilityEntity row) {
        return new UnavailabilityViewDTO(row.getId(), row.getStartDate(), row.getEndDate(), row.getReason());
    }

    private static boolean approvedEvent(AppointmentsEntity event) {
        return event.getStatus() == AppointmentStatus.SCHEDULED && event.getApprovalStatus() == AppointmentApprovalStatus.APPROVED
                && event.getInitialDate() != null && event.getFinalDate() != null
                && event.getFinalDate().isAfter(event.getInitialDate());
    }

    private static boolean publishedActive(ServiceScheduleEntity schedule) {
        return schedule.getStatus() == ScheduleStatus.PUBLISHED && approvedEvent(schedule.getAppointment());
    }

    private static void ensureOpen(ServiceScheduleEntity schedule) {
        if (!approvedEvent(schedule.getAppointment()) || !schedule.getAppointment().getInitialDate().isAfter(LocalDateTime.now())
                || schedule.getStatus() == ScheduleStatus.CANCELLED) throw invalid("schedule_not_available");
    }

    private static String parseArrival(String time) {
        if (time == null || time.isBlank()) return null;
        if (!time.matches("[0-9]{2}:[0-9]{2}")) throw invalid("schedule_arrival_invalid");
        try { return LocalTime.parse(time).toString(); }
        catch (DateTimeParseException error) { throw invalid("schedule_arrival_invalid"); }
    }
}
