package com.smartverse.churchlitebackend.controller.schedules;

import com.smartverse.churchlitebackend.endpoints.*;
import com.smartverse.churchlitebackend.service.schedules.MinistryTeamService;
import com.smartverse.churchlitebackend.service.schedules.ScheduleBusinessService;
import com.smartverse.churchlitebackend.service.schedules.ScheduleSwapService;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.RestController;

import java.time.LocalDate;
import java.util.UUID;

@RestController
public class ScheduleController implements GetMyMinistries, GetMyLedMinistries, GetMinistryTeam, SearchMinistryTeamCandidates,
        UpsertMinistryMember, RemoveMinistryMember, SaveMinistrySkill,
        RemoveMinistrySkill, GetMinistrySchedules, SaveServiceSchedule,
        PublishServiceSchedule, CancelServiceSchedule, GetEligibleScheduleMembers,
        AssignScheduleMember, RemoveScheduleAssignment, GetCrossMinistrySchedules,
        GetMySchedules, RespondScheduleAssignment, GetMyUnavailabilities,
        SaveMemberUnavailability, DeleteMemberUnavailability, GetSwapCandidates,
        RequestScheduleSwap, RespondScheduleSwapPeer, ReviewScheduleSwapLeader,
        GetMemberMinistries {
    private final MinistryTeamService team;
    private final ScheduleBusinessService schedules;
    private final ScheduleSwapService swaps;

    public ScheduleController(MinistryTeamService team, ScheduleBusinessService schedules, ScheduleSwapService swaps) {
        this.team = team;
        this.schedules = schedules;
        this.swaps = swaps;
    }

    @Override
    public ResponseEntity<GetMyMinistriesOutput> getMyMinistries() {
        var output = new GetMyMinistriesOutput();
        output.ministries = team.mine();
        return ResponseEntity.ok(output);
    }

    @Override
    public ResponseEntity<GetMyLedMinistriesOutput> getMyLedMinistries() {
        var output = new GetMyLedMinistriesOutput();
        output.ministries = team.managed();
        return ResponseEntity.ok(output);
    }

    @Override
    public ResponseEntity<GetMinistryTeamOutput> getMinistryTeam(UUID ministryId) {
        var value = team.team(ministryId);
        var output = new GetMinistryTeamOutput();
        output.members = value.members();
        output.skills = value.skills();
        output.ministry = value.ministry();
        return ResponseEntity.ok(output);
    }

    @Override
    public ResponseEntity<SearchMinistryTeamCandidatesOutput> searchMinistryTeamCandidates(String search, UUID ministryId) {
        var output = new SearchMinistryTeamCandidatesOutput();
        output.members = team.findPeople(ministryId, search);
        return ResponseEntity.ok(output);
    }

    @Override
    public ResponseEntity<UpsertMinistryMemberOutput> upsertMinistryMember(UpsertMinistryMemberInput input) {
        var output = new UpsertMinistryMemberOutput();
        output.member = team.upsert(input.ministryId, input.memberId, input.role, input.skillIds);
        return ResponseEntity.ok(output);
    }

    @Override
    public ResponseEntity<RemoveMinistryMemberOutput> removeMinistryMember(RemoveMinistryMemberInput input) {
        var output = new RemoveMinistryMemberOutput();
        output.removed = team.remove(input.ministryId, input.memberId);
        return ResponseEntity.ok(output);
    }

    @Override
    public ResponseEntity<SaveMinistrySkillOutput> saveMinistrySkill(SaveMinistrySkillInput input) {
        var output = new SaveMinistrySkillOutput();
        output.skill = team.saveSkill(input.ministryId, input.skillId, input.name, input.description);
        return ResponseEntity.ok(output);
    }

    @Override
    public ResponseEntity<RemoveMinistrySkillOutput> removeMinistrySkill(RemoveMinistrySkillInput input) {
        var output = new RemoveMinistrySkillOutput();
        output.removed = team.removeSkill(input.ministryId, input.skillId);
        return ResponseEntity.ok(output);
    }

    @Override
    public ResponseEntity<GetMinistrySchedulesOutput> getMinistrySchedules(LocalDate endDate, LocalDate startDate, UUID ministryId) {
        var value = schedules.list(ministryId, startDate, endDate);
        var output = new GetMinistrySchedulesOutput();
        output.events = value.events();
        output.schedules = value.schedules();
        return ResponseEntity.ok(output);
    }

    @Override
    public ResponseEntity<SaveServiceScheduleOutput> saveServiceSchedule(SaveServiceScheduleInput input) {
        var output = new SaveServiceScheduleOutput();
        output.schedule = schedules.save(input.appointmentId, input.ministryId, input.arrivalTime, input.notes);
        return ResponseEntity.ok(output);
    }

    @Override
    public ResponseEntity<PublishServiceScheduleOutput> publishServiceSchedule(PublishServiceScheduleInput input) {
        var output = new PublishServiceScheduleOutput();
        output.schedule = schedules.publish(input.scheduleId);
        return ResponseEntity.ok(output);
    }

    @Override
    public ResponseEntity<CancelServiceScheduleOutput> cancelServiceSchedule(CancelServiceScheduleInput input) {
        var output = new CancelServiceScheduleOutput();
        output.schedule = schedules.cancel(input.scheduleId);
        return ResponseEntity.ok(output);
    }

    @Override
    public ResponseEntity<GetEligibleScheduleMembersOutput> getEligibleScheduleMembers(UUID skillId, UUID ministryId, UUID appointmentId) {
        var output = new GetEligibleScheduleMembersOutput();
        output.candidates = schedules.eligible(appointmentId, ministryId, skillId);
        return ResponseEntity.ok(output);
    }

    @Override
    public ResponseEntity<AssignScheduleMemberOutput> assignScheduleMember(AssignScheduleMemberInput input) {
        var output = new AssignScheduleMemberOutput();
        output.assignment = schedules.assign(input.scheduleId, input.memberId, input.skillId, input.replacesAssignmentId);
        return ResponseEntity.ok(output);
    }

    @Override
    public ResponseEntity<RemoveScheduleAssignmentOutput> removeScheduleAssignment(RemoveScheduleAssignmentInput input) {
        var output = new RemoveScheduleAssignmentOutput();
        output.removed = schedules.remove(input.assignmentId);
        return ResponseEntity.ok(output);
    }

    @Override
    public ResponseEntity<GetCrossMinistrySchedulesOutput> getCrossMinistrySchedules(UUID memberId, UUID ministryId, LocalDate endDate, LocalDate startDate) {
        var output = new GetCrossMinistrySchedulesOutput();
        output.schedules = schedules.cross(startDate, endDate, ministryId, memberId);
        return ResponseEntity.ok(output);
    }

    @Override
    public ResponseEntity<GetMySchedulesOutput> getMySchedules() {
        var output = new GetMySchedulesOutput();
        output.schedules = schedules.mySchedules();
        output.swaps = swaps.mine();
        return ResponseEntity.ok(output);
    }

    @Override
    public ResponseEntity<RespondScheduleAssignmentOutput> respondScheduleAssignment(RespondScheduleAssignmentInput input) {
        var output = new RespondScheduleAssignmentOutput();
        output.assignment = schedules.respond(input.assignmentId, input.status, input.reason);
        return ResponseEntity.ok(output);
    }

    @Override
    public ResponseEntity<GetMyUnavailabilitiesOutput> getMyUnavailabilities() {
        var output = new GetMyUnavailabilitiesOutput();
        output.unavailabilities = schedules.unavailabilities();
        return ResponseEntity.ok(output);
    }

    @Override
    public ResponseEntity<SaveMemberUnavailabilityOutput> saveMemberUnavailability(SaveMemberUnavailabilityInput input) {
        var output = new SaveMemberUnavailabilityOutput();
        output.unavailability = schedules.saveUnavailability(input.unavailabilityId, input.startDate, input.endDate, input.reason);
        return ResponseEntity.ok(output);
    }

    @Override
    public ResponseEntity<DeleteMemberUnavailabilityOutput> deleteMemberUnavailability(DeleteMemberUnavailabilityInput input) {
        var output = new DeleteMemberUnavailabilityOutput();
        output.removed = schedules.deleteUnavailability(input.unavailabilityId);
        return ResponseEntity.ok(output);
    }

    @Override
    public ResponseEntity<GetSwapCandidatesOutput> getSwapCandidates(UUID assignmentId) {
        var output = new GetSwapCandidatesOutput();
        output.candidates = swaps.candidates(assignmentId);
        return ResponseEntity.ok(output);
    }

    @Override
    public ResponseEntity<RequestScheduleSwapOutput> requestScheduleSwap(RequestScheduleSwapInput input) {
        var output = new RequestScheduleSwapOutput();
        output.swap = swaps.request(input.assignmentId, input.targetMemberId, input.reason);
        return ResponseEntity.ok(output);
    }

    @Override
    public ResponseEntity<RespondScheduleSwapPeerOutput> respondScheduleSwapPeer(RespondScheduleSwapPeerInput input) {
        var output = new RespondScheduleSwapPeerOutput();
        output.swap = swaps.peer(input.swapId, input.accept);
        return ResponseEntity.ok(output);
    }

    @Override
    public ResponseEntity<ReviewScheduleSwapLeaderOutput> reviewScheduleSwapLeader(ReviewScheduleSwapLeaderInput input) {
        var output = new ReviewScheduleSwapLeaderOutput();
        output.swap = swaps.review(input.swapId, input.approve, input.targetMemberId, input.note);
        return ResponseEntity.ok(output);
    }

    @Override
    public ResponseEntity<GetMemberMinistriesOutput> getMemberMinistries(UUID memberId) {
        var output = new GetMemberMinistriesOutput();
        output.ministries = team.memberMinistries(memberId);
        return ResponseEntity.ok(output);
    }
}
