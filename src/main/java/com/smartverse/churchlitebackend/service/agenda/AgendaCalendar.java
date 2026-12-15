package com.smartverse.churchlitebackend.service.agenda;

import com.smartverse.churchlitebackend.authorization.exception.ServiceException;
import com.smartverse.churchlitebackend.dtos.AgendaEventDTO;
import com.smartverse.churchlitebackend.entities.AppointmentsEntity;
import com.smartverse.churchlitebackend.enums.AppointmentApprovalStatus;
import com.smartverse.churchlitebackend.enums.AppointmentStatus;
import com.smartverse.churchlitebackend.repository.agenda.AgendaAppointments;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;

import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

@Component
public class AgendaCalendar {
    private final AgendaAppointments appointments;

    public AgendaCalendar(AgendaAppointments appointments) {
        this.appointments = appointments;
    }

    public List<AppointmentsEntity> approved(LocalDate from, LocalDate to, UUID spaceId, boolean publicOnly) {
        if (from == null || to == null || to.isBefore(from) || from.plusDays(366).isBefore(to)) {
            throw invalid("agenda_range_invalid");
        }
        return appointments.overlapping(from.atStartOfDay(), to.plusDays(1).atStartOfDay(),
                        AppointmentStatus.SCHEDULED, AppointmentApprovalStatus.APPROVED)
                .stream().filter(event -> !publicOnly || event.isPublicEvent())
                .filter(event -> spaceId == null || event.isReserveAllSpaces()
                        || event.getChurchSpace() != null && spaceId.equals(event.getChurchSpace().getId()))
                .toList();
    }

    public static AgendaEventDTO view(AppointmentsEntity event) {
        var type = event.getEventsType();
        var space = event.getChurchSpace();
        var ministry = event.getMinistry();
        return new AgendaEventDTO(event.getId(), type.getName(), event.getDescription(), type.getName(), type.getColor(),
                ministry == null ? null : ministry.getName(), space == null ? null : space.getId(),
                space == null ? null : space.getName(), event.isReserveAllSpaces(),
                event.getInitialDate(), event.getFinalDate());
    }

    public static List<LocalDateTime> starts(LocalDateTime start, LocalDateTime end, String days, LocalDate until) {
        if (start == null || end == null || !end.isAfter(start)) throw invalid("agenda_dates_invalid");
        if (until == null && (days == null || days.isBlank())) return List.of(start);
        if (until == null || until.isBefore(start.toLocalDate()) || until.isAfter(start.toLocalDate().plusDays(730))) {
            throw invalid("agenda_recurrence_invalid");
        }
        if (days == null || days.isBlank()) throw invalid("agenda_recurrence_days_required");
        Set<DayOfWeek> selected;
        try {
            selected = Arrays.stream(days.split(",")).map(String::strip).filter(value -> !value.isBlank())
                    .map(value -> DayOfWeek.valueOf(value.toUpperCase(Locale.ROOT))).collect(Collectors.toSet());
        } catch (IllegalArgumentException ex) {
            throw invalid("agenda_recurrence_days_required");
        }
        var result = start.toLocalDate().datesUntil(until.plusDays(1))
                .filter(date -> selected.contains(date.getDayOfWeek())).map(date -> date.atTime(start.toLocalTime())).toList();
        if (result.isEmpty()) throw invalid("agenda_recurrence_days_required");
        return result;
    }

    public List<AppointmentsEntity> conflicts(AppointmentsEntity event, AppointmentApprovalStatus approval, Set<UUID> ignored) {
        return appointments.overlapping(event.getInitialDate(), event.getFinalDate(), AppointmentStatus.SCHEDULED, approval)
                .stream().filter(other -> !ignored.contains(other.getId()))
                .filter(other -> sameReservation(event, other)).toList();
    }

    public void ensureFree(List<AppointmentsEntity> events, Set<UUID> ignored) {
        for (int i = 0; i < events.size(); i++) {
            var event = events.get(i);
            if (!conflicts(event, AppointmentApprovalStatus.APPROVED, ignored).isEmpty()
                    || events.subList(0, i).stream().anyMatch(earlier ->
                        sameReservation(event, earlier) && overlaps(event, earlier))) {
                throw new ServiceException(HttpStatus.CONFLICT, "agenda_space_conflict");
            }
        }
    }

    private static boolean sameReservation(AppointmentsEntity first, AppointmentsEntity second) {
        return first.isReserveAllSpaces() || second.isReserveAllSpaces()
                || first.getChurchSpace() != null && second.getChurchSpace() != null
                && Objects.equals(first.getChurchSpace().getId(), second.getChurchSpace().getId());
    }

    private static boolean overlaps(AppointmentsEntity first, AppointmentsEntity second) {
        return first.getInitialDate().isBefore(second.getFinalDate()) && first.getFinalDate().isAfter(second.getInitialDate());
    }

    public static ServiceException invalid(String key) {
        return new ServiceException(HttpStatus.BAD_REQUEST, key);
    }
}
