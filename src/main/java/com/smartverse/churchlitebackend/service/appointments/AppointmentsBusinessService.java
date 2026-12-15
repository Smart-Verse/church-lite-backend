package com.smartverse.churchlitebackend.service.appointments;

import com.smartverse.churchlitebackend.authorization.exception.ServiceException;
import com.smartverse.churchlitebackend.dtos.AppointmentsDTO;
import com.smartverse.churchlitebackend.entities.AppointmentsEntity;
import com.smartverse.churchlitebackend.entities.ChurchSpaceEntity;
import com.smartverse.churchlitebackend.enums.AppointmentApprovalStatus;
import com.smartverse.churchlitebackend.enums.AppointmentStatus;
import com.smartverse.churchlitebackend.enums.RecurrenceType;
import com.smartverse.churchlitebackend.repository.agenda.AgendaAppointments;
import com.smartverse.churchlitebackend.repository.schedules.Schedules;
import com.smartverse.churchlitebackend.repository.schedules.ScheduleAssignments;
import com.smartverse.churchlitebackend.repository.schedules.SchedulePeople;
import com.smartverse.churchlitebackend.service.schedules.ScheduleAvailabilityService;
import com.smartverse.churchlitebackend.repositories.ChurchSpaceRepository;
import com.smartverse.churchlitebackend.service.agenda.AgendaAccess;
import com.smartverse.churchlitebackend.service.agenda.AgendaBusinessService;
import com.smartverse.churchlitebackend.service.agenda.AgendaCalendar;
import com.smartverse.churchlitebackend.services.AppointmentsService;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Duration;
import java.util.List;
import java.util.Set;
import java.util.UUID;

@Service
public class AppointmentsBusinessService extends AppointmentsService {
    private final AgendaAppointments appointments;
    private final AgendaCalendar calendar;
    private final AgendaAccess access;
    private final AgendaBusinessService agenda;
    private final ChurchSpaceRepository spaces;
    private final Schedules schedules;
    private final ScheduleAssignments assignments;
    private final SchedulePeople people;
    private final ScheduleAvailabilityService availability;

    public AppointmentsBusinessService(AgendaAppointments appointments, AgendaCalendar calendar, AgendaAccess access,
                                       AgendaBusinessService agenda, ChurchSpaceRepository spaces, Schedules schedules,
                                       ScheduleAssignments assignments, SchedulePeople people, ScheduleAvailabilityService availability) {
        this.appointments = appointments;
        this.calendar = calendar;
        this.access = access;
        this.agenda = agenda;
        this.spaces = spaces;
        this.schedules = schedules;
        this.assignments = assignments;
        this.people = people;
        this.availability = availability;
    }

    @Transactional
    public List<AppointmentsDTO> createRecurring(AppointmentsDTO input) {
        return create(input, input.recurrenceType == RecurrenceType.WEEKLY);
    }

    @Override
    @Transactional
    public AppointmentsDTO save(AppointmentsDTO input) {
        return create(input, false).getFirst();
    }

    private List<AppointmentsDTO> create(AppointmentsDTO input, boolean weekly) {
        validate(input);
        if (weekly && input.recurrenceEndDate == null) throw AgendaCalendar.invalid("agenda_recurrence_invalid");
        var space = requestedSpace(input);
        var starts = AgendaCalendar.starts(input.initialDate, input.finalDate, weekly ? input.recurrenceDays : null,
                weekly ? input.recurrenceEndDate : null);
        var duration = Duration.between(input.initialDate, input.finalDate);
        var groupId = weekly ? UUID.randomUUID() : null;
        var events = starts.stream().map(start -> {
            var event = dtoConverter.toEntity(input, null);
            event.setId(null);
            event.setInitialDate(start);
            event.setFinalDate(start.plus(duration));
            event.setRecurrenceType(weekly ? RecurrenceType.WEEKLY : RecurrenceType.NONE);
            event.setRecurrenceGroupId(groupId);
            if (!weekly) {
                event.setRecurrenceDays(null);
                event.setRecurrenceEndDate(null);
            }
            event.setStatus(AppointmentStatus.SCHEDULED);
            event.setChurchSpace(space);
            if (space != null) event.setLocal(space.getName());
            event.setPublicEvent(input.approvalStatus == null || input.publicEvent);
            return event;
        }).toList();
        return dtoConverter.toDTO(agenda.submitForApproval(events), null);
    }

    private ChurchSpaceEntity requestedSpace(AppointmentsDTO input) {
        if (input.reserveAllSpaces || input.churchSpace == null) return null;
        if (input.churchSpace.id == null) throw AgendaCalendar.invalid("agenda_space_not_found");
        return spaces.findById(input.churchSpace.id).filter(ChurchSpaceEntity::isActive)
                .orElseThrow(() -> AgendaCalendar.invalid("agenda_space_not_found"));
    }

    @Override
    @Transactional
    public AppointmentsDTO update(AppointmentsDTO input, UUID id) {
        validate(input);
        appointments.lockCalendar();
        var current = editable(id);
        var draft = dtoConverter.toEntity(input, null);
        if ((draft.isReserveAllSpaces() || draft.getChurchSpace() != null) && !access.canApprove()) throw AgendaAccess.denied();
        var newStatus = input.status == null ? current.getStatus() : input.status;
        if (newStatus == AppointmentStatus.SCHEDULED
                && (!input.initialDate.equals(current.getInitialDate()) || !input.finalDate.equals(current.getFinalDate())
                    || current.getStatus() == AppointmentStatus.CANCELLED)) {
            for (var assignment : assignments.findActiveForEvent(id)) {
                var memberId = assignment.getPersonMember().getId();
                people.lock(memberId).orElseThrow(() -> AgendaCalendar.invalid("team_member_invalid"));
                availability.requireAvailable(memberId, draft, assignment.getId());
            }
        }
        current.setStatus(newStatus);
        current.setDescription(draft.getDescription());
        current.setLocal(draft.getLocal());
        current.setEventsType(draft.getEventsType());
        if (draft.getUserConfiguration() != null) current.setUserConfiguration(draft.getUserConfiguration());
        current.setInitialDate(draft.getInitialDate());
        current.setFinalDate(draft.getFinalDate());
        if (input.approvalStatus != null) {
            current.setPublicEvent(draft.isPublicEvent());
            current.setChurchSpace(draft.getChurchSpace());
            current.setReserveAllSpaces(draft.isReserveAllSpaces());
            current.setMinistry(draft.getMinistry());
        }
        if (current.getStatus() == AppointmentStatus.SCHEDULED) calendar.ensureFree(List.of(current), Set.of(id));
        return dtoConverter.toDTO(current, null);
    }

    @Override
    @Transactional
    public void delete(UUID id) {
        appointments.lockCalendar();
        var appointment = editable(id);
        if (schedules.existsByAppointmentId(id)) throw new ServiceException(HttpStatus.CONFLICT, "schedule_event_has_schedules");
        appointments.delete(appointment);
    }

    private AppointmentsEntity editable(UUID id) {
        var current = appointments.findById(id).orElseThrow(
                () -> new ServiceException(HttpStatus.NOT_FOUND, "agenda_event_not_found"));
        if (current.getApprovalStatus() != AppointmentApprovalStatus.APPROVED
                || (current.getRequestedByAccessId() != null || current.getChurchSpace() != null
                    || current.isReserveAllSpaces()) && !access.canApprove()) {
            throw AgendaAccess.denied();
        }
        return current;
    }

    private static void validate(AppointmentsDTO value) {
        if (value == null || value.eventsType == null || value.eventsType.id == null) {
            throw AgendaCalendar.invalid("agenda_event_required");
        }
        if (value.initialDate == null || value.finalDate == null || !value.finalDate.isAfter(value.initialDate)) {
            throw AgendaCalendar.invalid("agenda_dates_invalid");
        }
    }
}
