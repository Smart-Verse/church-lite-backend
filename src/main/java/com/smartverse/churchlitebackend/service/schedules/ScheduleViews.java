package com.smartverse.churchlitebackend.service.schedules;

import com.smartverse.churchlitebackend.dtos.ScheduleAssignmentViewDTO;
import com.smartverse.churchlitebackend.dtos.ServiceScheduleViewDTO;
import com.smartverse.churchlitebackend.entities.ServiceScheduleAssignmentEntity;
import com.smartverse.churchlitebackend.entities.ServiceScheduleEntity;
import com.smartverse.churchlitebackend.service.agenda.AgendaCalendar;

import java.util.List;

final class ScheduleViews {
    private ScheduleViews() {}

    static ScheduleAssignmentViewDTO assignment(ServiceScheduleAssignmentEntity item, boolean includeReason) {
        return assignment(item, includeReason, false);
    }

    private static ScheduleAssignmentViewDTO assignment(ServiceScheduleAssignmentEntity item, boolean includeReason, boolean replaced) {
        var person = item.getPersonMember().getPerson();
        var skill = item.getMinistrySkill();
        return new ScheduleAssignmentViewDTO(item.getId(), item.getPersonMember().getId(), person.getName(),
                person.getImage(), skill == null ? null : skill.getId(), skill == null ? null : skill.getName(),
                item.getConfirmationStatus(), replaced, item.getAssignedAt(), includeReason ? item.getDeclineReason() : null);
    }

    static ServiceScheduleViewDTO schedule(ServiceScheduleEntity schedule, List<ServiceScheduleAssignmentEntity> assignments,
                                           boolean includePrivateNotes) {
        var replaced = assignments.stream().map(ServiceScheduleAssignmentEntity::getReplacesAssignmentId)
                .filter(java.util.Objects::nonNull).collect(java.util.stream.Collectors.toSet());
        return new ServiceScheduleViewDTO(schedule.getId(), AgendaCalendar.view(schedule.getAppointment()),
                MinistryTeamService.option(schedule.getMinistry()), schedule.getStatus(), schedule.getArrivalTime(),
                includePrivateNotes ? schedule.getNotes() : null,
                assignments.stream().map(item -> assignment(item, includePrivateNotes, replaced.contains(item.getId()))).toList());
    }
}
