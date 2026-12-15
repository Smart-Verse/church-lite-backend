package com.smartverse.churchlitebackend.service.agenda;

import com.smartverse.churchlitebackend.authorization.exception.ServiceException;
import com.smartverse.churchlitebackend.config.context.RequestUserContext;
import com.smartverse.churchlitebackend.dtos.*;
import com.smartverse.churchlitebackend.entities.AppointmentsEntity;
import com.smartverse.churchlitebackend.entities.ChurchSpaceEntity;
import com.smartverse.churchlitebackend.entities.MinistryEntity;
import com.smartverse.churchlitebackend.enums.*;
import com.smartverse.churchlitebackend.repository.agenda.AgendaAppointments;
import com.smartverse.churchlitebackend.repository.memberportal.MemberDashboardRepository;
import com.smartverse.churchlitebackend.repositories.ChurchSpaceRepository;
import com.smartverse.churchlitebackend.repositories.EventsTypeRepository;
import com.smartverse.churchlitebackend.repositories.MinistryRepository;
import com.smartverse.churchlitebackend.service.notification.NotificationBusinessService;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Duration;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.*;
import java.util.stream.Collectors;

import static com.smartverse.churchlitebackend.service.agenda.AgendaCalendar.invalid;

@Service
public class AgendaBusinessService {
    private final AgendaAppointments appointments;
    private final ChurchSpaceRepository spaces;
    private final EventsTypeRepository eventTypes;
    private final MinistryRepository ministries;
    private final MemberDashboardRepository members;
    private final AgendaAccess access;
    private final AgendaCalendar calendar;
    private final NotificationBusinessService notifications;

    public AgendaBusinessService(AgendaAppointments appointments, ChurchSpaceRepository spaces,
                                 EventsTypeRepository eventTypes, MinistryRepository ministries,
                                 MemberDashboardRepository members, AgendaAccess access, AgendaCalendar calendar,
                                 NotificationBusinessService notifications) {
        this.appointments = appointments;
        this.spaces = spaces;
        this.eventTypes = eventTypes;
        this.ministries = ministries;
        this.members = members;
        this.access = access;
        this.calendar = calendar;
        this.notifications = notifications;
    }

    public record Board(List<AgendaEventDTO> events, List<AgendaOptionDTO> spaces, List<AgendaOptionDTO> eventTypes,
                        List<AgendaOptionDTO> ministries, boolean leader, boolean approver, boolean pastor, int pending) {}
    public record Preview(List<AgendaConflictDTO> conflicts, int occurrences) {}

    @Transactional(readOnly = true)
    public Board list(LocalDate start, LocalDate end, UUID spaceId) {
        access.requireMemberProfileLink();
        var led = access.ledMinistries();
        boolean approver = access.canApprove();
        var options = approver ? ministries.findAll().stream().filter(MinistryEntity::isActive).toList() : led;
        var pending = approver ? pendingEvents().stream().map(AgendaBusinessService::seriesKey).distinct().count() : 0;
        return new Board(calendar.approved(start, end, spaceId, !RequestUserContext.isStaff() && !approver)
                .stream().map(AgendaCalendar::view).toList(),
                spaceOptions(), eventTypes.findAll().stream()
                .map(type -> new AgendaOptionDTO(type.getId(), type.getName(), type.getColor()))
                .sorted(Comparator.comparing(AgendaOptionDTO::getName)).toList(),
                options.stream().map(ministry -> new AgendaOptionDTO(ministry.getId(), ministry.getName(), ministry.getColor()))
                        .sorted(Comparator.comparing(AgendaOptionDTO::getName)).toList(),
                !led.isEmpty(), approver, access.isPastor(), Math.toIntExact(pending));
    }

    public List<AgendaOptionDTO> spaceOptions() {
        return spaces.findAll().stream().filter(ChurchSpaceEntity::isActive)
                .map(space -> new AgendaOptionDTO(space.getId(), space.getName(), space.getColor()))
                .sorted(Comparator.comparing(AgendaOptionDTO::getName)).toList();
    }

    @Transactional(readOnly = true)
    public List<AgendaRequestDTO> mine() {
        access.requireMemberProfileLink();
        return grouped(appointments.findByRequestedByAccessIdOrderByInitialDateDesc(RequestUserContext.getRequired())
                .stream().filter(event -> event.getStatus() == AppointmentStatus.SCHEDULED).toList(), false);
    }

    @Transactional(readOnly = true)
    public List<AgendaRequestDTO> pending() {
        requireApprover();
        return grouped(pendingEvents(), true);
    }

    @Transactional(readOnly = true)
    public Preview preview(AgendaEventDraftDTO draft) {
        boolean reviewer = authorizeDraft(draft);
        var occurrences = draftEvents(draft);
        var conflicts = new ArrayList<AgendaConflictDTO>();
        for (var event : occurrences) {
            for (var conflict : calendar.conflicts(event, AppointmentApprovalStatus.APPROVED, Set.of())) {
                var visible = conflict.isPublicEvent() || reviewer || RequestUserContext.isStaff();
                conflicts.add(new AgendaConflictDTO(visible ? conflict.getId() : null,
                        visible ? AgendaCalendar.view(conflict) : null, event.getInitialDate(), false));
            }
            for (var conflict : calendar.conflicts(event, AppointmentApprovalStatus.PENDING_APPROVAL, Set.of())) {
                conflicts.add(new AgendaConflictDTO(reviewer ? conflict.getId() : null,
                        reviewer ? AgendaCalendar.view(conflict) : null, event.getInitialDate(), true));
            }
        }
        try {
            calendar.ensureFree(occurrences, Set.of());
        } catch (ServiceException exception) {
            if (conflicts.stream().noneMatch(conflict -> !conflict.pending)) {
                conflicts.add(new AgendaConflictDTO(null, null, occurrences.getFirst().getInitialDate(), false));
            }
        }
        return new Preview(conflicts, occurrences.size());
    }

    @Transactional
    public AgendaRequestDTO request(AgendaEventDraftDTO draft) {
        authorizeDraft(draft);
        return requestView(submitForApproval(draftEvents(draft)), false);
    }

    @Transactional
    public List<AppointmentsEntity> submitForApproval(List<AppointmentsEntity> occurrences) {
        appointments.lockCalendar();
        calendar.ensureFree(occurrences, Set.of());
        var accessId = RequestUserContext.getRequired();
        for (var event : occurrences) {
            event.setRequestedByAccessId(accessId);
            event.setApprovalStatus(AppointmentApprovalStatus.PENDING_APPROVAL);
            event.setReviewedAt(null);
            event.setReviewedByAccessId(null);
            event.setRejectionReason(null);
        }
        var saved = appointments.saveAll(occurrences);
        var first = saved.getFirst();
        access.approverAccessIds().forEach(recipient -> notify(recipient, NotificationType.APPOINTMENT_PENDING_APPROVAL,
                "Solicitação de evento", "Há um evento aguardando aprovação.", first));
        return saved;
    }

    @Transactional
    public boolean cancel(UUID appointmentId) {
        access.requireMemberProfileLink();
        appointments.lockCalendar();
        var events = series(appointmentId, null);
        if (!RequestUserContext.getRequired().equals(events.getFirst().getRequestedByAccessId())) throw AgendaAccess.denied();
        ensurePending(events);
        events.forEach(event -> event.setStatus(AppointmentStatus.CANCELLED));
        return true;
    }

    @Transactional
    public AgendaRequestDTO review(UUID appointmentId, UUID recurrenceGroupId, AppointmentApprovalStatus decision, String reason) {
        requireApprover();
        if (decision != AppointmentApprovalStatus.APPROVED && decision != AppointmentApprovalStatus.REJECTED) {
            throw invalid("agenda_decision_invalid");
        }
        var note = normalize(reason, 500);
        if (decision == AppointmentApprovalStatus.REJECTED && note == null) throw invalid("agenda_rejection_required");
        appointments.lockCalendar();
        var events = series(appointmentId, recurrenceGroupId);
        ensurePending(events);
        if (decision == AppointmentApprovalStatus.APPROVED) calendar.ensureFree(events, Set.of());
        var reviewer = RequestUserContext.getRequired();
        var reviewedAt = LocalDateTime.now();
        events.forEach(event -> {
            event.setApprovalStatus(decision);
            event.setReviewedAt(reviewedAt);
            event.setReviewedByAccessId(reviewer);
            event.setRejectionReason(decision == AppointmentApprovalStatus.REJECTED ? note : null);
        });
        var first = events.getFirst();
        boolean approved = decision == AppointmentApprovalStatus.APPROVED;
        notify(first.getRequestedByAccessId(),
                approved ? NotificationType.APPOINTMENT_APPROVED : NotificationType.APPOINTMENT_REJECTED,
                approved ? "Evento aprovado" : "Evento reprovado",
                first.getEventsType().getName(), first);
        return requestView(events, false);
    }

    private boolean authorizeDraft(AgendaEventDraftDTO draft) {
        if (draft == null) throw invalid("agenda_event_required");
        access.requireMemberProfileLink();
        boolean approver = access.canApprove();
        if (!approver && !access.leads(draft.ministryId)) throw AgendaAccess.denied();
        return approver;
    }

    private void requireApprover() {
        access.requireMemberProfileLink();
        if (!access.canApprove()) throw AgendaAccess.denied();
    }

    private List<AppointmentsEntity> draftEvents(AgendaEventDraftDTO draft) {
        if (draft.eventTypeId == null || !draft.reserveAllSpaces && draft.spaceId == null) throw invalid("agenda_event_required");
        var type = eventTypes.findById(draft.eventTypeId).orElseThrow(() -> invalid("agenda_event_required"));
        var space = draft.reserveAllSpaces ? null : spaces.findById(draft.spaceId).filter(ChurchSpaceEntity::isActive)
                .orElseThrow(() -> invalid("agenda_space_not_found"));
        var ministry = draft.ministryId == null ? null : ministries.findById(draft.ministryId).filter(MinistryEntity::isActive)
                .orElseThrow(() -> invalid("agenda_ministry_not_found"));
        var starts = AgendaCalendar.starts(draft.initialDate, draft.finalDate, draft.recurrenceDays, draft.recurrenceEndDate);
        var duration = Duration.between(draft.initialDate, draft.finalDate);
        var recurrence = draft.recurrenceEndDate == null ? null : UUID.randomUUID();
        var description = normalize(draft.description, 255);
        return starts.stream().map(start -> {
            var event = new AppointmentsEntity();
            event.setEventsType(type);
            event.setChurchSpace(space);
            event.setMinistry(ministry);
            event.setReserveAllSpaces(draft.reserveAllSpaces);
            event.setPublicEvent(draft.publicEvent);
            event.setInitialDate(start);
            event.setFinalDate(start.plus(duration));
            event.setDescription(description);
            event.setLocal(space == null ? null : space.getName());
            event.setStatus(AppointmentStatus.SCHEDULED);
            event.setRecurrenceType(recurrence == null ? RecurrenceType.NONE : RecurrenceType.WEEKLY);
            event.setRecurrenceGroupId(recurrence);
            event.setRecurrenceDays(recurrence == null ? null : draft.recurrenceDays);
            event.setRecurrenceEndDate(draft.recurrenceEndDate);
            return event;
        }).toList();
    }

    private List<AppointmentsEntity> pendingEvents() {
        return appointments.findByStatusAndApprovalStatusOrderByInitialDate(
                AppointmentStatus.SCHEDULED, AppointmentApprovalStatus.PENDING_APPROVAL);
    }

    private List<AppointmentsEntity> series(UUID appointmentId, UUID groupId) {
        if (groupId == null && appointmentId == null) throw invalid("agenda_event_required");
        if (groupId == null) {
            var event = appointments.findById(appointmentId).orElseThrow(AgendaBusinessService::notFound);
            if (event.getRecurrenceGroupId() == null) return List.of(event);
            groupId = event.getRecurrenceGroupId();
        }
        var events = appointments.findByRecurrenceGroupIdOrderByInitialDate(groupId);
        if (events.isEmpty()) throw notFound();
        return events;
    }

    private static void ensurePending(List<AppointmentsEntity> events) {
        if (events.stream().anyMatch(event -> event.getStatus() != AppointmentStatus.SCHEDULED
                || event.getApprovalStatus() != AppointmentApprovalStatus.PENDING_APPROVAL)) {
            throw new ServiceException(HttpStatus.CONFLICT, "agenda_request_not_pending");
        }
    }

    private List<AgendaRequestDTO> grouped(List<AppointmentsEntity> items, boolean checkConflict) {
        return items.stream().collect(Collectors.groupingBy(AgendaBusinessService::seriesKey, LinkedHashMap::new, Collectors.toList()))
                .values().stream().map(events -> requestView(events, checkConflict)).toList();
    }

    private AgendaRequestDTO requestView(List<AppointmentsEntity> events, boolean checkConflict) {
        var ordered = events.stream().sorted(Comparator.comparing(AppointmentsEntity::getInitialDate)).toList();
        var first = ordered.getFirst();
        var requester = first.getRequestedByAccessId() == null ? null
                : members.findByAccessUserHash(first.getRequestedByAccessId()).map(member -> member.getPerson().getName())
                .orElse(first.getUserConfiguration() == null ? null : first.getUserConfiguration().getName());
        boolean blocked = checkConflict && ordered.stream().anyMatch(event ->
                !calendar.conflicts(event, AppointmentApprovalStatus.APPROVED, Set.of()).isEmpty());
        return new AgendaRequestDTO(first.getId(), first.getRecurrenceGroupId(), AgendaCalendar.view(first),
                ordered.stream().map(AgendaCalendar::view).toList(), requester, first.getApprovalStatus(), first.getRejectionReason(), blocked);
    }

    private void notify(UUID recipient, NotificationType type, String title, String message, AppointmentsEntity event) {
        notifications.createForAccess(recipient, type, title, message, "APPOINTMENT", event.getId(), "/member/agenda",
                type + ":" + seriesKey(event) + ":" + recipient);
    }

    private static UUID seriesKey(AppointmentsEntity event) {
        return event.getRecurrenceGroupId() == null ? event.getId() : event.getRecurrenceGroupId();
    }

    private static String normalize(String value, int max) {
        if (value == null || value.isBlank()) return null;
        if (value.strip().length() > max) throw invalid("agenda_text_too_long");
        return value.strip();
    }

    private static ServiceException notFound() {
        return new ServiceException(HttpStatus.NOT_FOUND, "agenda_event_not_found");
    }
}
