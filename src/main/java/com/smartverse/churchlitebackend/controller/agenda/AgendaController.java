package com.smartverse.churchlitebackend.controller.agenda;

import com.smartverse.churchlitebackend.endpoints.*;
import com.smartverse.churchlitebackend.service.agenda.AgendaBusinessService;
import com.smartverse.churchlitebackend.service.agenda.AgendaConfiguration;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.RestController;

import java.time.LocalDate;
import java.util.UUID;

@RestController
public class AgendaController implements GetPublicAgenda, GetMemberAgenda, GetMyAppointmentRequests,
        CheckAppointmentConflicts, RequestAppointment, CancelAppointmentRequest,
        GetPendingAppointmentRequests, ReviewAppointmentRequest, GetAgendaApprovers,
        AddAgendaApprover, RemoveAgendaApprover, GetPublicAgendaLink,
        RotatePublicAgendaLink, SetPublicAgendaEnabled {
    private final AgendaBusinessService agenda;
    private final AgendaConfiguration configuration;

    public AgendaController(AgendaBusinessService agenda, AgendaConfiguration configuration) {
        this.agenda = agenda;
        this.configuration = configuration;
    }

    @Override
    public ResponseEntity<GetPublicAgendaOutput> getPublicAgenda(UUID spaceId, LocalDate endDate, LocalDate startDate, UUID token) {
        var value = configuration.publicAgenda(token, startDate, endDate, spaceId);
        var output = new GetPublicAgendaOutput();
        output.churchName = value.name();
        output.spaces = value.spaces();
        output.events = value.events();
        return ResponseEntity.ok(output);
    }

    @Override
    public ResponseEntity<GetMemberAgendaOutput> getMemberAgenda(UUID spaceId, LocalDate endDate, LocalDate startDate) {
        var value = agenda.list(startDate, endDate, spaceId);
        var output = new GetMemberAgendaOutput();
        output.spaces = value.spaces();
        output.events = value.events();
        output.eventTypes = value.eventTypes();
        output.ledMinistries = value.ministries();
        output.isMinistryLeader = value.leader();
        output.isAgendaApprover = value.approver();
        output.isPastor = value.pastor();
        output.pendingCount = value.pending();
        output.publicToken = configuration.enabledToken();
        return ResponseEntity.ok(output);
    }

    @Override
    public ResponseEntity<GetMyAppointmentRequestsOutput> getMyAppointmentRequests() {
        var output = new GetMyAppointmentRequestsOutput();
        output.requests = agenda.mine();
        return ResponseEntity.ok(output);
    }

    @Override
    public ResponseEntity<CheckAppointmentConflictsOutput> checkAppointmentConflicts(CheckAppointmentConflictsInput input) {
        var value = agenda.preview(input.draft);
        var output = new CheckAppointmentConflictsOutput();
        output.conflicts = value.conflicts();
        output.occurrences = value.occurrences();
        return ResponseEntity.ok(output);
    }

    @Override
    public ResponseEntity<RequestAppointmentOutput> requestAppointment(RequestAppointmentInput input) {
        var output = new RequestAppointmentOutput();
        output.request = agenda.request(input.draft);
        return ResponseEntity.ok(output);
    }

    @Override
    public ResponseEntity<CancelAppointmentRequestOutput> cancelAppointmentRequest(CancelAppointmentRequestInput input) {
        var output = new CancelAppointmentRequestOutput();
        output.cancelled = agenda.cancel(input.appointmentId);
        return ResponseEntity.ok(output);
    }

    @Override
    public ResponseEntity<GetPendingAppointmentRequestsOutput> getPendingAppointmentRequests() {
        var output = new GetPendingAppointmentRequestsOutput();
        output.requests = agenda.pending();
        return ResponseEntity.ok(output);
    }

    @Override
    public ResponseEntity<ReviewAppointmentRequestOutput> reviewAppointmentRequest(ReviewAppointmentRequestInput input) {
        var output = new ReviewAppointmentRequestOutput();
        output.request = agenda.review(input.appointmentId, input.recurrenceGroupId, input.decision, input.rejectionReason);
        return ResponseEntity.ok(output);
    }

    @Override
    public ResponseEntity<GetAgendaApproversOutput> getAgendaApprovers() {
        var output = new GetAgendaApproversOutput();
        output.approvers = configuration.approvers();
        output.isPastor = configuration.isPastor();
        return ResponseEntity.ok(output);
    }

    @Override
    public ResponseEntity<AddAgendaApproverOutput> addAgendaApprover(AddAgendaApproverInput input) {
        var output = new AddAgendaApproverOutput();
        output.approver = configuration.appoint(input.memberId);
        return ResponseEntity.ok(output);
    }

    @Override
    public ResponseEntity<RemoveAgendaApproverOutput> removeAgendaApprover(RemoveAgendaApproverInput input) {
        var output = new RemoveAgendaApproverOutput();
        output.removed = configuration.revoke(input.approverId);
        return ResponseEntity.ok(output);
    }

    @Override
    public ResponseEntity<GetPublicAgendaLinkOutput> getPublicAgendaLink() {
        var value = configuration.link(false, null);
        var output = new GetPublicAgendaLinkOutput();
        output.token = value.token();
        output.enabled = value.enabled();
        return ResponseEntity.ok(output);
    }

    @Override
    public ResponseEntity<RotatePublicAgendaLinkOutput> rotatePublicAgendaLink(RotatePublicAgendaLinkInput input) {
        var value = configuration.link(input.confirm, null);
        var output = new RotatePublicAgendaLinkOutput();
        output.token = value.token();
        output.enabled = value.enabled();
        return ResponseEntity.ok(output);
    }

    @Override
    public ResponseEntity<SetPublicAgendaEnabledOutput> setPublicAgendaEnabled(SetPublicAgendaEnabledInput input) {
        var value = configuration.link(false, input.enabled);
        var output = new SetPublicAgendaEnabledOutput();
        output.token = value.token();
        output.enabled = value.enabled();
        return ResponseEntity.ok(output);
    }
}
