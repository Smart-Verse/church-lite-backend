package com.smartverse.churchlitebackend.service.agenda;

import com.smartverse.churchlitebackend.authorization.exception.ServiceException;
import com.smartverse.churchlitebackend.config.context.RequestUserContext;
import com.smartverse.churchlitebackend.entities.ChurchConfigurationEntity;
import com.smartverse.churchlitebackend.entities.MinistryEntity;
import com.smartverse.churchlitebackend.entities.PersonMemberEntity;
import com.smartverse.churchlitebackend.enums.MinistryMemberRole;
import com.smartverse.churchlitebackend.repository.agenda.AgendaApprovers;
import com.smartverse.churchlitebackend.repository.agenda.AgendaChurches;
import com.smartverse.churchlitebackend.repository.memberportal.MemberDashboardRepository;
import com.smartverse.churchlitebackend.repository.ministry.MinistryMemberships;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;

import java.util.List;
import java.util.Objects;
import java.util.UUID;

@Component
public class AgendaAccess {
    private final AgendaChurches churches;
    private final AgendaApprovers approvers;
    private final MemberDashboardRepository people;
    private final MinistryMemberships memberships;

    public AgendaAccess(AgendaChurches churches, AgendaApprovers approvers, MemberDashboardRepository people,
                        MinistryMemberships memberships) {
        this.churches = churches;
        this.approvers = approvers;
        this.people = people;
        this.memberships = memberships;
    }

    public ChurchConfigurationEntity church() {
        return churches.findFirstByOrderByIdAsc().orElseThrow(
                () -> new ServiceException(HttpStatus.NOT_FOUND, "agenda_church_not_found"));
    }

    public PersonMemberEntity member() {
        return people.findByAccessUserHash(RequestUserContext.getRequired()).orElseThrow(AgendaAccess::denied);
    }

    public void requireMemberProfileLink() {
        if (!RequestUserContext.isStaff() && !isPastor()) member();
    }

    public UUID pastorAccessId() {
        return churches.findFirstByOrderByIdAsc().map(ChurchConfigurationEntity::getLeader)
                .map(leader -> leader.getHash()).orElse(null);
    }

    public boolean isPastor() {
        return RequestUserContext.getRequired().equals(pastorAccessId());
    }

    public List<UUID> approverAccessIds() {
        return java.util.stream.Stream.concat(java.util.stream.Stream.of(pastorAccessId()),
                approvers.findCurrent().stream().map(approver -> approver.getAccessUserHash()))
                .filter(Objects::nonNull).distinct().toList();
    }

    public boolean canApprove() {
        return approverAccessIds().contains(RequestUserContext.getRequired());
    }

    public List<MinistryEntity> ledMinistries() {
        return memberships.findLedMinistries(RequestUserContext.getRequired(), MinistryMemberRole.LEADER);
    }

    public boolean leads(UUID ministryId) {
        return ministryId != null && memberships.findLedMinistries(RequestUserContext.getRequired(), MinistryMemberRole.LEADER)
                .stream().anyMatch(ministry -> ministryId.equals(ministry.getId()));
    }

    public static ServiceException denied() {
        return new ServiceException(HttpStatus.FORBIDDEN, "agenda_access_denied");
    }
}
