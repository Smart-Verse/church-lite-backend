package com.smartverse.churchlitebackend.service.agenda;

import com.smartverse.churchlitebackend.authorization.exception.ServiceException;
import com.smartverse.churchlitebackend.authorization.tenant.TenantContext;
import com.smartverse.churchlitebackend.config.context.RequestUserContext;
import com.smartverse.churchlitebackend.config.security.repository.AuthenticationRepository;
import com.smartverse.churchlitebackend.dtos.AgendaApproverViewDTO;
import com.smartverse.churchlitebackend.dtos.AgendaEventDTO;
import com.smartverse.churchlitebackend.dtos.AgendaOptionDTO;
import com.smartverse.churchlitebackend.entities.AgendaApproverEntity;
import com.smartverse.churchlitebackend.entities.PublicAgendaLinkEntity;
import com.smartverse.churchlitebackend.enums.TypePersonChurch;
import com.smartverse.churchlitebackend.repository.agenda.AgendaAppointments;
import com.smartverse.churchlitebackend.repository.agenda.AgendaApprovers;
import com.smartverse.churchlitebackend.repository.agenda.AgendaLinks;
import com.smartverse.churchlitebackend.repository.agenda.AgendaChurches;
import com.smartverse.churchlitebackend.repositories.PersonMemberRepository;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.*;

@Service
public class AgendaConfiguration {
    private final AgendaAccess access;
    private final AgendaApprovers approvers;
    private final AgendaLinks links;
    private final AgendaChurches churches;
    private final AgendaAppointments appointments;
    private final PersonMemberRepository members;
    private final AuthenticationRepository accounts;
    private final AgendaTenants tenants;
    private final AgendaCalendar calendar;
    private final AgendaBusinessService agenda;

    public AgendaConfiguration(AgendaAccess access, AgendaApprovers approvers, AgendaLinks links, AgendaChurches churches, AgendaAppointments appointments,
                               PersonMemberRepository members, AuthenticationRepository accounts, AgendaTenants tenants,
                               AgendaCalendar calendar, AgendaBusinessService agenda) {
        this.access = access;
        this.approvers = approvers;
        this.links = links;
        this.churches = churches;
        this.appointments = appointments;
        this.members = members;
        this.accounts = accounts;
        this.tenants = tenants;
        this.calendar = calendar;
        this.agenda = agenda;
    }

    public record PublicBoard(String name, List<AgendaOptionDTO> spaces, List<AgendaEventDTO> events) {}
    public record Link(UUID token, boolean enabled) {}

    @Transactional
    public PublicBoard publicAgenda(UUID token, LocalDate start, LocalDate end, UUID spaceId) {
        if (token == null) throw missingLink();
        var tenant = links.findByTokenAndActiveTrue(token).map(PublicAgendaLinkEntity::getTenant)
                .orElseThrow(AgendaConfiguration::missingLink);
        return tenants.inSchema(tenant, () -> {
            var church = access.church();
            if (!church.isPublicAgendaEnabled()) throw missingLink();
            return new PublicBoard(church.getName(), agenda.spaceOptions(),
                    calendar.approved(start, end, spaceId, true).stream().map(AgendaCalendar::view).toList());
        });
    }

    @Transactional
    public UUID enabledToken() {
        var tenant = TenantContext.getCurrentTenant().toLowerCase(Locale.ROOT);
        if (churches.findFirstByOrderByIdAsc().filter(church -> church.isPublicAgendaEnabled()).isEmpty()) return null;
        return tenants.inSchema("admin", () -> links.findByTenant(tenant).filter(PublicAgendaLinkEntity::isActive)
                .map(PublicAgendaLinkEntity::getToken).orElse(null));
    }

    @Transactional
    public Link link(boolean rotate, Boolean enabled) {
        if (!RequestUserContext.isStaff()) throw AgendaAccess.denied();
        var tenant = TenantContext.getCurrentTenant().toLowerCase(Locale.ROOT);
        var church = churches.lock(access.church().getId()).orElseThrow(AgendaConfiguration::missingLink);
        var defaultEnabled = church.isPublicAgendaEnabled();
        if (enabled != null) church.setPublicAgendaEnabled(enabled);
        return tenants.inSchema("admin", () -> {
            links.lockLink(tenant);
            var link = links.findByTenant(tenant).orElseGet(() -> {
                var created = new PublicAgendaLinkEntity();
                created.setTenant(tenant);
                created.setToken(UUID.randomUUID());
                created.setCreatedAt(LocalDateTime.now());
                created.setActive(defaultEnabled);
                return created;
            });
            if (enabled != null) link.setActive(enabled);
            if (rotate) {
                link.setToken(UUID.randomUUID());
                link.setRotatedAt(LocalDateTime.now());
            }
            links.save(link);
            return new Link(link.getToken(), link.isActive());
        });
    }

    @Transactional(readOnly = true)
    public List<AgendaApproverViewDTO> approvers() {
        var result = new ArrayList<AgendaApproverViewDTO>();
        var leader = access.church().getLeader();
        if (leader != null) result.add(new AgendaApproverViewDTO(leader.getId(), leader.getName(), true));
        approvers.findCurrent().stream().map(AgendaConfiguration::view).forEach(result::add);
        return result;
    }

    public boolean isPastor() {
        return access.isPastor();
    }

    @Transactional
    public AgendaApproverViewDTO appoint(UUID memberId) {
        if (!access.isPastor()) throw AgendaAccess.denied();
        if (memberId == null) throw AgendaCalendar.invalid("agenda_approver_member_required");
        var tenant = TenantContext.getCurrentTenant();
        var eligible = tenants.inSchema("admin", () -> Set.copyOf(accounts.findActiveConfirmedAccessIds(tenant)));
        appointments.lockCalendar();
        var member = members.findById(memberId)
                .filter(person -> person.getPerson().getType() == TypePersonChurch.MEMBER
                        && person.getAccessUserHash() != null && eligible.contains(person.getAccessUserHash()))
                .orElseThrow(() -> AgendaCalendar.invalid("agenda_approver_member_required"));
        if (member.getAccessUserHash().equals(access.pastorAccessId())) {
            throw AgendaCalendar.invalid("agenda_pastor_already_approver");
        }
        var approver = approvers.findByPersonMemberId(memberId).orElseGet(AgendaApproverEntity::new);
        approver.setPersonMember(member);
        approver.setAccessUserHash(member.getAccessUserHash());
        approver.setAppointedByAccessId(RequestUserContext.getRequired());
        approver.setAppointedAt(LocalDateTime.now());
        approver.setActive(true);
        return view(approvers.save(approver));
    }

    @Transactional
    public boolean revoke(UUID id) {
        if (!access.isPastor()) throw AgendaAccess.denied();
        if (id == null) throw AgendaCalendar.invalid("agenda_approver_member_required");
        appointments.lockCalendar();
        var approver = approvers.findById(id).orElseThrow(
                () -> new ServiceException(HttpStatus.NOT_FOUND, "agenda_approver_not_found"));
        approver.setActive(false);
        return true;
    }

    private static AgendaApproverViewDTO view(AgendaApproverEntity row) {
        return new AgendaApproverViewDTO(row.getId(), row.getPersonMember().getPerson().getName(), false);
    }

    private static ServiceException missingLink() {
        return new ServiceException(HttpStatus.NOT_FOUND, "agenda_link_unavailable");
    }
}
