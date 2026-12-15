package com.smartverse.churchlitebackend.service.schedules;

import com.smartverse.churchlitebackend.authorization.exception.ServiceException;
import com.smartverse.churchlitebackend.config.context.RequestUserContext;
import com.smartverse.churchlitebackend.dtos.ScheduleCandidateDTO;
import com.smartverse.churchlitebackend.dtos.ScheduleSwapViewDTO;
import com.smartverse.churchlitebackend.entities.PersonMemberEntity;
import com.smartverse.churchlitebackend.entities.ScheduleSwapRequestEntity;
import com.smartverse.churchlitebackend.entities.ServiceScheduleAssignmentEntity;
import com.smartverse.churchlitebackend.enums.*;
import com.smartverse.churchlitebackend.repository.agenda.AgendaAppointments;
import com.smartverse.churchlitebackend.repository.schedules.SchedulePeople;
import com.smartverse.churchlitebackend.repository.schedules.ScheduleSwaps;
import com.smartverse.churchlitebackend.service.agenda.AgendaAccess;
import com.smartverse.churchlitebackend.service.agenda.AgendaCalendar;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import static com.smartverse.churchlitebackend.service.schedules.MinistryTeamService.invalid;
import static com.smartverse.churchlitebackend.service.schedules.MinistryTeamService.text;

@Service
public class ScheduleSwapService {
    private final AgendaAppointments appointments;
    private final SchedulePeople people;
    private final ScheduleSwaps swaps;
    private final ScheduleBusinessService schedules;
    private final MinistryTeamService team;
    private final ScheduleAvailabilityService availability;

    public ScheduleSwapService(AgendaAppointments appointments, SchedulePeople people, ScheduleSwaps swaps,
                               ScheduleBusinessService schedules, MinistryTeamService team, ScheduleAvailabilityService availability) {
        this.appointments = appointments;
        this.people = people;
        this.swaps = swaps;
        this.schedules = schedules;
        this.team = team;
        this.availability = availability;
    }

    @Transactional(readOnly = true)
    public List<ScheduleSwapViewDTO> mine() {
        var member = people.findByAccessUserHash(RequestUserContext.getRequired()).map(PersonMemberEntity::getId).orElse(null);
        var managed = new ArrayList<>(team.managed().stream().map(ministry -> ministry.id).toList());
        if (managed.isEmpty()) managed.add(new UUID(0, 0));
        return swaps.findVisible(member, managed).stream().map(this::view).toList();
    }

    @Transactional(readOnly = true)
    public List<ScheduleCandidateDTO> candidates(UUID assignmentId) {
        var assignment = schedules.assignment(assignmentId);
        if (!RequestUserContext.getRequired().equals(assignment.getPersonMember().getAccessUserHash())) {
            team.requireManager(ministryId(assignment));
        }
        schedules.requireFuturePublished(assignment.getSchedule());
        var skill = assignment.getMinistrySkill();
        return availability.candidates(assignment.getSchedule().getAppointment(), ministryId(assignment),
                        skill == null ? null : skill.getId(), assignment.getPersonMember().getId()).stream()
                .filter(candidate -> candidate.availability == ScheduleAvailability.AVAILABLE)
                .filter(candidate -> people.findById(candidate.id).map(PersonMemberEntity::getAccessUserHash).isPresent())
                .toList();
    }

    @Transactional
    public ScheduleSwapViewDTO request(UUID assignmentId, UUID targetId, String reason) {
        appointments.lockCalendar();
        var assignment = schedules.assignment(assignmentId);
        schedules.requireOwnAvailable(assignment);
        var previous = assignment.getConfirmationStatus();
        if ((previous != ScheduleConfirmationStatus.PENDING && previous != ScheduleConfirmationStatus.CONFIRMED)
                || swaps.existsByAssignmentIdAndStatusIn(assignmentId, ScheduleBusinessService.OPEN_SWAPS)) {
            throw conflict("schedule_swap_already_open");
        }
        var target = targetId == null ? null : validateTarget(assignment, targetId);
        var swap = new ScheduleSwapRequestEntity();
        swap.setAssignment(assignment);
        swap.setRequesterMember(assignment.getPersonMember());
        swap.setTargetMember(target);
        swap.setStatus(target == null ? ScheduleSwapStatus.PENDING_LEADER : ScheduleSwapStatus.PENDING_PEER);
        swap.setOriginalStatus(previous);
        swap.setCreatedAt(LocalDateTime.now());
        swap.setReason(text(reason, 500, "schedule_reason_invalid"));
        assignment.setConfirmationStatus(ScheduleConfirmationStatus.SWAP_REQUESTED);
        var saved = swaps.save(swap);
        if (target == null) {
            schedules.notifyLeaders(assignment, NotificationType.SCHEDULE_SWAP_REQUESTED, "Substituição solicitada", saved.getId());
        } else {
            schedules.notify(target.getAccessUserHash(), assignment, NotificationType.SCHEDULE_SWAP_REQUESTED,
                    "Convite para substituição", saved.getId());
        }
        return view(saved);
    }

    @Transactional
    public ScheduleSwapViewDTO peer(UUID swapId, boolean accept) {
        appointments.lockCalendar();
        var swap = requireSwap(swapId);
        var target = swap.getTargetMember();
        if (target == null || !RequestUserContext.getRequired().equals(target.getAccessUserHash())) throw AgendaAccess.denied();
        var assignment = swap.getAssignment();
        schedules.requireFuturePublished(assignment.getSchedule());
        ensureStatus(swap, ScheduleSwapStatus.PENDING_PEER);
        if (accept) {
            validateTarget(assignment, target.getId());
            swap.setStatus(ScheduleSwapStatus.PENDING_LEADER);
            schedules.notifyLeaders(assignment, NotificationType.SCHEDULE_SWAP_ACCEPTED, "Troca aguardando aprovação", swap.getId());
        } else {
            swap.setStatus(ScheduleSwapStatus.REJECTED);
            assignment.setConfirmationStatus(swap.getOriginalStatus());
        }
        swap.setPeerRespondedAt(LocalDateTime.now());
        schedules.notify(swap.getRequesterMember().getAccessUserHash(), assignment,
                accept ? NotificationType.SCHEDULE_SWAP_ACCEPTED : NotificationType.SCHEDULE_SWAP_REJECTED,
                accept ? "Convite de troca aceito" : "Convite de troca recusado", swap.getId());
        return view(swap);
    }

    @Transactional
    public ScheduleSwapViewDTO review(UUID swapId, boolean approve, UUID targetId, String note) {
        appointments.lockCalendar();
        var swap = requireSwap(swapId);
        var assignment = swap.getAssignment();
        team.requireManager(ministryId(assignment));
        schedules.requireFuturePublished(assignment.getSchedule());
        ensureStatus(swap, ScheduleSwapStatus.PENDING_LEADER);
        var target = swap.getTargetMember();
        if (approve) {
            if (target != null && targetId != null && !target.getId().equals(targetId)) throw invalid("schedule_swap_peer_required");
            target = validateTarget(assignment, target == null ? targetId : target.getId());
            swap.setTargetMember(target);
            swap.setStatus(ScheduleSwapStatus.APPROVED);
            assignment.setPersonMember(target);
            assignment.setAssignedAt(LocalDateTime.now());
            assignment.setAssignedByAccessId(RequestUserContext.getRequired());
            assignment.setDeclineReason(null);
            assignment.setRespondedAt(swap.getPeerRespondedAt() == null ? null : LocalDateTime.now());
            assignment.setConfirmationStatus(swap.getPeerRespondedAt() == null
                    ? ScheduleConfirmationStatus.PENDING : ScheduleConfirmationStatus.CONFIRMED);
        } else {
            swap.setStatus(ScheduleSwapStatus.REJECTED);
            assignment.setConfirmationStatus(swap.getOriginalStatus());
        }
        swap.setLeaderReviewedByAccessId(RequestUserContext.getRequired());
        swap.setLeaderReviewedAt(LocalDateTime.now());
        swap.setLeaderNote(text(note, 500, "schedule_reason_invalid"));
        var type = approve ? NotificationType.SCHEDULE_SWAP_APPROVED : NotificationType.SCHEDULE_SWAP_REJECTED;
        var title = approve ? "Troca aprovada" : "Troca reprovada";
        schedules.notify(swap.getRequesterMember().getAccessUserHash(), assignment, type, title, swap.getId());
        if (target != null) schedules.notify(target.getAccessUserHash(), assignment, type, title, swap.getId());
        return view(swap);
    }

    private PersonMemberEntity validateTarget(ServiceScheduleAssignmentEntity item, UUID candidate) {
        if (candidate == null || candidate.equals(item.getPersonMember().getId())) throw invalid("schedule_swap_target_required");
        var member = schedules.lockMember(candidate);
        if (member.getAccessUserHash() == null) throw invalid("schedule_swap_target_required");
        var link = team.activeMembership(ministryId(item), candidate);
        schedules.validateSkill(item.getSchedule(), link, item.getMinistrySkill() == null ? null : item.getMinistrySkill().getId());
        availability.requireAvailable(candidate, item.getSchedule().getAppointment(), null);
        return member;
    }

    private ScheduleSwapViewDTO view(ScheduleSwapRequestEntity item) {
        var assignment = item.getAssignment();
        var schedule = assignment.getSchedule();
        var accessId = RequestUserContext.getRequired();
        var target = item.getTargetMember();
        return new ScheduleSwapViewDTO(item.getId(), assignment.getId(), AgendaCalendar.view(schedule.getAppointment()),
                MinistryTeamService.option(schedule.getMinistry()), assignment.getMinistrySkill() == null ? null : assignment.getMinistrySkill().getName(),
                item.getRequesterMember().getPerson().getName(), target == null ? null : target.getPerson().getName(),
                item.getStatus(), item.getReason(), item.getLeaderNote(),
                item.getStatus() == ScheduleSwapStatus.PENDING_PEER && target != null && accessId.equals(target.getAccessUserHash()),
                item.getStatus() == ScheduleSwapStatus.PENDING_LEADER && team.canManage(schedule.getMinistry().getId()),
                accessId.equals(item.getRequesterMember().getAccessUserHash()));
    }

    private ScheduleSwapRequestEntity requireSwap(UUID id) {
        if (id == null) throw invalid("schedule_swap_not_found");
        return swaps.findById(id).orElseThrow(() -> invalid("schedule_swap_not_found"));
    }

    private static void ensureStatus(ScheduleSwapRequestEntity swap, ScheduleSwapStatus expected) {
        if (swap.getStatus() != expected || swap.getAssignment().getConfirmationStatus() != ScheduleConfirmationStatus.SWAP_REQUESTED) {
            throw conflict("schedule_swap_not_pending");
        }
    }

    private static UUID ministryId(ServiceScheduleAssignmentEntity item) {
        return item.getSchedule().getMinistry().getId();
    }

    private static ServiceException conflict(String key) { return new ServiceException(HttpStatus.CONFLICT, key); }
}
