package com.smartverse.churchlitebackend.service.schedules;

import com.smartverse.churchlitebackend.authorization.exception.ServiceException;
import com.smartverse.churchlitebackend.authorization.tenant.TenantContext;
import com.smartverse.churchlitebackend.config.context.RequestUserContext;
import com.smartverse.churchlitebackend.config.security.repository.AuthenticationRepository;
import com.smartverse.churchlitebackend.dtos.*;
import com.smartverse.churchlitebackend.entities.*;
import com.smartverse.churchlitebackend.enums.MinistryMemberRole;
import com.smartverse.churchlitebackend.enums.TypePersonChurch;
import com.smartverse.churchlitebackend.repository.ministry.Ministries;
import com.smartverse.churchlitebackend.repository.ministry.MinistryMemberships;
import com.smartverse.churchlitebackend.repository.schedules.*;
import com.smartverse.churchlitebackend.service.agenda.AgendaAccess;
import com.smartverse.churchlitebackend.service.agenda.AgendaTenants;
import org.springframework.data.domain.PageRequest;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.*;
import java.util.stream.Collectors;

@Service
public class MinistryTeamService {
    private final Ministries ministries;
    private final MinistryMemberships memberships;
    private final SchedulePeople people;
    private final MinistrySkills skills;
    private final TeamSkills teamSkills;
    private final AgendaAccess access;
    private final AgendaTenants tenants;
    private final AuthenticationRepository accounts;

    public MinistryTeamService(Ministries ministries, MinistryMemberships memberships, SchedulePeople people,
                               MinistrySkills skills, TeamSkills teamSkills, AgendaAccess access,
                               AgendaTenants tenants, AuthenticationRepository accounts) {
        this.ministries = ministries;
        this.memberships = memberships;
        this.people = people;
        this.skills = skills;
        this.teamSkills = teamSkills;
        this.access = access;
        this.tenants = tenants;
        this.accounts = accounts;
    }

    public record Team(AgendaOptionDTO ministry, List<MinistryTeamMemberDTO> members, List<MinistrySkillViewDTO> skills) {}

    public boolean isAdministrator() { return RequestUserContext.isStaff() || access.isPastor(); }

    public boolean canManage(UUID ministryId) { return isAdministrator() || access.leads(ministryId); }

    public void requireManager(UUID ministryId) {
        access.requireMemberProfileLink();
        if (!canManage(ministryId)) throw new ServiceException(HttpStatus.FORBIDDEN, "schedule_access_denied");
    }

    @Transactional(readOnly = true)
    public List<AgendaOptionDTO> managed() {
        access.requireMemberProfileLink();
        var scope = isAdministrator() ? ministries.findAll() : access.ledMinistries();
        return scope.stream().filter(MinistryEntity::isActive).map(MinistryTeamService::option)
                .sorted(Comparator.comparing(AgendaOptionDTO::getName)).toList();
    }

    @Transactional(readOnly = true)
    public List<MyMinistryDTO> mine() {
        var member = people.findByAccessUserHash(RequestUserContext.getRequired()).orElse(null);
        if (member == null) return List.of();
        boolean administrator = isAdministrator();
        return memberships.findByPersonMemberIdAndActiveTrue(member.getId()).stream()
                .filter(link -> link.getMinistry().isActive())
                .map(link -> {
                    var ministry = link.getMinistry();
                    return new MyMinistryDTO(ministry.getId(), ministry.getName(), ministry.getColor(),
                            administrator || link.getRole() == MinistryMemberRole.LEADER);
                })
                .sorted(Comparator.comparing(MyMinistryDTO::getName)).toList();
    }

    @Transactional(readOnly = true)
    public List<AgendaOptionDTO> memberMinistries(UUID memberId) {
        if (!RequestUserContext.isStaff()) throw AgendaAccess.denied();
        if (memberId == null) return List.of();
        return memberships.findByPersonMemberIdAndActiveTrue(memberId).stream()
                .filter(link -> link.getMinistry().isActive()).map(link -> option(link.getMinistry())).toList();
    }

    @Transactional(readOnly = true)
    public Team team(UUID ministryId) {
        requireManager(ministryId);
        var ministry = activeMinistry(ministryId);
        var byMembership = teamSkills.findByMinistryMemberMinistryId(ministryId).stream()
                .filter(link -> link.getMinistrySkill().isActive()).collect(Collectors.groupingBy(
                        link -> link.getMinistryMember().getId(),
                        Collectors.mapping(link -> link.getMinistrySkill().getId(), Collectors.toList())));
        return new Team(option(ministry), memberships.findForMinistry(ministryId).stream().filter(MinistryMemberEntity::isActive)
                .map(link -> view(link, byMembership.getOrDefault(link.getId(), List.of()))).toList(),
                skills.findByMinistryIdOrderByName(ministryId).stream().map(MinistryTeamService::skillView).toList());
    }

    @Transactional(readOnly = true)
    public List<AgendaOptionDTO> findPeople(UUID ministryId, String search) {
        requireManager(ministryId);
        if (search == null || search.strip().length() < 2) return List.of();
        return people.findCandidates(TypePersonChurch.MEMBER, search.strip(), PageRequest.of(0, 30)).stream()
                .map(member -> new AgendaOptionDTO(member.getId(), member.getPerson().getName(), null)).toList();
    }

    @Transactional
    public MinistryTeamMemberDTO upsert(UUID ministryId, UUID memberId, MinistryMemberRole role, List<UUID> skillIds) {
        requireManager(ministryId);
        boolean administrator = isAdministrator();
        Set<UUID> eligible = Set.of();
        if (role == MinistryMemberRole.LEADER && administrator) {
            var tenant = TenantContext.getCurrentTenant();
            eligible = tenants.inSchema("admin", () -> Set.copyOf(accounts.findActiveConfirmedAccessIds(tenant)));
        }
        var ministry = lockMinistry(ministryId);
        var member = memberId == null ? null : people.lock(memberId).orElse(null);
        if (member == null || member.getPerson().getType() != TypePersonChurch.MEMBER) throw invalid("team_member_invalid");
        var link = memberships.findByMinistryIdAndPersonMemberId(ministryId, memberId).orElseGet(MinistryMemberEntity::new);
        var target = role == null ? link.getRole() == null ? MinistryMemberRole.MEMBER : link.getRole() : role;
        if (!administrator && target != link.getRole() && target == MinistryMemberRole.LEADER) throw AgendaAccess.denied();
        if (!administrator && link.getRole() == MinistryMemberRole.LEADER && target != MinistryMemberRole.LEADER) throw AgendaAccess.denied();
        if (role == MinistryMemberRole.LEADER && administrator && (member.getAccessUserHash() == null || !eligible.contains(member.getAccessUserHash()))) {
            throw invalid("ministry_leader_access_required");
        }
        link.setMinistry(ministry);
        link.setPersonMember(member);
        link.setRole(target);
        link.setActive(true);
        if (link.getJoinedAt() == null) link.setJoinedAt(LocalDateTime.now());
        var saved = memberships.save(link);
        var existing = teamSkills.findByMinistryMemberId(saved.getId());
        if (skillIds != null) {
            var selected = new LinkedHashSet<>(skillIds);
            teamSkills.deleteAll(existing.stream().filter(item -> !selected.contains(item.getMinistrySkill().getId())).toList());
            existing.forEach(item -> selected.remove(item.getMinistrySkill().getId()));
            for (var id : selected) {
                var row = new MinistryMemberSkillEntity();
                row.setMinistryMember(saved);
                row.setMinistrySkill(requireSkill(ministryId, id));
                teamSkills.save(row);
            }
        }
        return view(saved, skillIds(saved));
    }

    @Transactional
    public boolean remove(UUID ministryId, UUID memberId) {
        requireManager(ministryId);
        lockMinistry(ministryId);
        var link = activeMembership(ministryId, memberId);
        if (link.getRole() == MinistryMemberRole.LEADER && !isAdministrator()) throw AgendaAccess.denied();
        link.setActive(false);
        return true;
    }

    @Transactional
    public MinistrySkillViewDTO saveSkill(UUID ministryId, UUID id, String name, String description) {
        requireManager(ministryId);
        var ministry = lockMinistry(ministryId);
        var label = text(name, 120, "team_skill_invalid");
        if (label == null) throw invalid("team_skill_invalid");
        if (skills.findByMinistryIdOrderByName(ministryId).stream()
                .anyMatch(skill -> !skill.getId().equals(id) && skill.getName().equalsIgnoreCase(label))) {
            throw new ServiceException(HttpStatus.CONFLICT, "team_skill_exists");
        }
        var skill = id == null ? new MinistrySkillEntity() : skills.findByIdAndMinistryId(id, ministryId)
                .orElseThrow(() -> invalid("team_skill_invalid"));
        skill.setMinistry(ministry);
        skill.setName(label);
        skill.setDescription(text(description, 500, "team_skill_invalid"));
        skill.setActive(true);
        return skillView(skills.save(skill));
    }

    @Transactional
    public boolean removeSkill(UUID ministryId, UUID id) {
        requireManager(ministryId);
        lockMinistry(ministryId);
        requireSkill(ministryId, id).setActive(false);
        return true;
    }

    public MinistryEntity activeMinistry(UUID id) {
        if (id == null) throw invalid("agenda_ministry_not_found");
        return ministries.findById(id).filter(MinistryEntity::isActive)
                .orElseThrow(() -> invalid("agenda_ministry_not_found"));
    }

    public MinistryMemberEntity activeMembership(UUID ministryId, UUID memberId) {
        return memberships.findByMinistryIdAndPersonMemberId(ministryId, memberId).filter(MinistryMemberEntity::isActive)
                .orElseThrow(() -> invalid("team_member_invalid"));
    }

    public MinistrySkillEntity requireSkill(UUID ministryId, UUID skillId) {
        if (skillId == null) throw invalid("team_skill_invalid");
        return skills.findByIdAndMinistryId(skillId, ministryId).filter(MinistrySkillEntity::isActive)
                .orElseThrow(() -> invalid("team_skill_invalid"));
    }

    public List<UUID> skillIds(MinistryMemberEntity link) {
        return teamSkills.findByMinistryMemberId(link.getId()).stream().map(MinistryMemberSkillEntity::getMinistrySkill)
                .filter(MinistrySkillEntity::isActive).map(MinistrySkillEntity::getId).toList();
    }

    public List<MinistryMemberEntity> activeTeam(UUID ministryId) {
        return memberships.findForMinistry(ministryId).stream().filter(MinistryMemberEntity::isActive).toList();
    }

    public static AgendaOptionDTO option(MinistryEntity ministry) {
        return new AgendaOptionDTO(ministry.getId(), ministry.getName(), ministry.getColor());
    }

    private MinistryEntity lockMinistry(UUID id) {
        if (id == null) throw invalid("agenda_ministry_not_found");
        return ministries.lock(id).filter(MinistryEntity::isActive)
                .orElseThrow(() -> invalid("agenda_ministry_not_found"));
    }

    private static MinistrySkillViewDTO skillView(MinistrySkillEntity skill) {
        return new MinistrySkillViewDTO(skill.getId(), skill.getName(), skill.getDescription(), skill.isActive());
    }

    private static MinistryTeamMemberDTO view(MinistryMemberEntity link, List<UUID> skillIds) {
        var member = link.getPersonMember();
        return new MinistryTeamMemberDTO(member.getId(), link.getId(), member.getPerson().getName(),
                member.getPerson().getImage(), link.getRole(), skillIds);
    }

    public static String text(String value, int max, String key) {
        if (value == null || value.isBlank()) return null;
        if (value.strip().length() > max) throw invalid(key);
        return value.strip();
    }

    public static ServiceException invalid(String key) { return new ServiceException(HttpStatus.BAD_REQUEST, key); }
}
