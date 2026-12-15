package com.smartverse.churchlitebackend.service.ministry;

import com.smartverse.churchlitebackend.authorization.exception.ServiceException;
import com.smartverse.churchlitebackend.authorization.tenant.TenantContext;
import com.smartverse.churchlitebackend.common.RequestData;
import com.smartverse.churchlitebackend.common.ResponseData;
import com.smartverse.churchlitebackend.config.database.TenantSchemaInterceptor;
import com.smartverse.churchlitebackend.config.migration.DBMigration;
import com.smartverse.churchlitebackend.config.security.repository.AuthenticationRepository;
import com.smartverse.churchlitebackend.dtos.MinistryDTO;
import com.smartverse.churchlitebackend.dtos.MinistryLeaderOptionDTO;
import com.smartverse.churchlitebackend.dtos.MinistryMemberDTO;
import com.smartverse.churchlitebackend.dtos.PersonDTO;
import com.smartverse.churchlitebackend.dtos.PersonMemberDTO;
import com.smartverse.churchlitebackend.entities.MinistryEntity;
import com.smartverse.churchlitebackend.entities.MinistryMemberEntity;
import com.smartverse.churchlitebackend.enums.MinistryMemberRole;
import com.smartverse.churchlitebackend.enums.TypePersonChurch;
import com.smartverse.churchlitebackend.repositories.PersonMemberRepository;
import com.smartverse.churchlitebackend.repository.agenda.AgendaAppointments;
import com.smartverse.churchlitebackend.repository.schedules.Schedules;
import com.smartverse.churchlitebackend.repository.ministry.Ministries;
import com.smartverse.churchlitebackend.repository.ministry.MinistryMemberships;
import com.smartverse.churchlitebackend.services.MinistryService;
import jakarta.persistence.EntityManager;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.regex.Pattern;

@Service
public class MinistryBusinessService extends MinistryService {
    private static final String SUMMARY_FIELDS = "id,name,description,color,active";
    private static final Pattern COLOR = Pattern.compile("#[a-fA-F0-9]{6}");

    private final Ministries ministries;
    private final MinistryMemberships memberships;
    private final PersonMemberRepository people;
    private final AuthenticationRepository users;
    private final DBMigration migration;
    private final TenantSchemaInterceptor schemas;
    private final EntityManager entityManager;
    private final AgendaAppointments appointments;
    private final Schedules schedules;

    public MinistryBusinessService(Ministries ministries, MinistryMemberships memberships, PersonMemberRepository people,
                                   AuthenticationRepository users, DBMigration migration,
                                   TenantSchemaInterceptor schemas, EntityManager entityManager,
                                   AgendaAppointments appointments, Schedules schedules) {
        this.ministries = ministries;
        this.memberships = memberships;
        this.people = people;
        this.users = users;
        this.migration = migration;
        this.schemas = schemas;
        this.entityManager = entityManager;
        this.appointments = appointments;
        this.schedules = schedules;
    }

    @Override
    @Transactional(readOnly = true)
    public ResponseData getAll(RequestData input) {
        input.displayFields = SUMMARY_FIELDS;
        return super.getAll(input);
    }

    @Override
    protected Sort createSort(String order) {
        var sort = order == null || order.isBlank() ? Sort.by("name")
                : super.createSort(order.strip().replaceFirst("(?i)^([a-z0-9_.]+)\\s+(asc|desc)$", "$1,$2"));
        return sort.and(Sort.by("id"));
    }

    @Override
    @Transactional(readOnly = true)
    public MinistryDTO get(UUID id) {
        return details(ministries.findById(id).orElseThrow(MinistryBusinessService::notFound));
    }

    @Override
    @Transactional
    public MinistryDTO save(MinistryDTO input) {
        var ministry = new MinistryEntity();
        return persist(ministry, input, leaderIds(input.members), activeAccessIdsFor(input.members));
    }

    @Override
    @Transactional
    public MinistryDTO update(MinistryDTO input, UUID id) {
        var leaders = leaderIds(input.members);
        var eligibleAccessIds = activeAccessIdsFor(input.members);
        var ministry = ministries.lock(id).orElseThrow(MinistryBusinessService::notFound);
        return persist(ministry, input, leaders, eligibleAccessIds);
    }

    @Override
    @Transactional
    public void delete(UUID id) {
        appointments.lockCalendar();
        var ministry = ministries.lock(id).orElseThrow(MinistryBusinessService::notFound);
        if (schedules.existsByMinistryId(id) || appointments.existsByMinistryId(id)) {
            ministry.setActive(false);
        } else {
            ministries.delete(ministry);
        }
    }

    @Transactional
    public List<MinistryLeaderOptionDTO> searchEligibleLeaders(String search) {
        var accessIds = activeAccessIds();
        if (accessIds.isEmpty()) return List.of();
        return memberships.findEligibleLeaders(accessIds, TypePersonChurch.MEMBER,
                search == null ? "" : search.strip(), PageRequest.of(0, 20));
    }

    private MinistryDTO persist(MinistryEntity ministry, MinistryDTO input, Set<UUID> leaders, Set<UUID> eligibleAccessIds) {
        var name = input.name == null ? "" : input.name.strip();
        if (name.isEmpty() || name.length() > 255) throw invalid("ministry_name_invalid");
        if (input.color == null || !COLOR.matcher(input.color).matches()) throw invalid("ministry_color_invalid");
        ministry.setName(name);
        ministry.setDescription(input.description == null || input.description.isBlank() ? null : input.description.strip());
        ministry.setColor(input.color);
        ministry.setActive(input.active);
        var saved = ministries.save(ministry);
        if (leaders != null) syncLeaders(saved, leaders, eligibleAccessIds);
        return details(saved);
    }

    private void syncLeaders(MinistryEntity ministry, Set<UUID> leaderIds, Set<UUID> eligibleAccessIds) {
        var current = new HashMap<UUID, MinistryMemberEntity>();
        for (var link : memberships.findForMinistry(ministry.getId())) {
            var memberId = link.getPersonMember().getId();
            current.put(memberId, link);
            if (isLeader(link) && !leaderIds.contains(memberId)) link.setRole(MinistryMemberRole.MEMBER);
        }
        for (var memberId : leaderIds) {
            var link = current.get(memberId);
            if (link != null && isLeader(link)) continue;
            var member = link == null ? people.findById(memberId).orElseThrow(MinistryBusinessService::invalidLeader)
                    : link.getPersonMember();
            if (member.getPerson().getType() != TypePersonChurch.MEMBER || member.getAccessUserHash() == null
                    || !eligibleAccessIds.contains(member.getAccessUserHash())) throw invalidLeader();
            if (link == null) {
                link = new MinistryMemberEntity();
                link.setMinistry(ministry);
                link.setPersonMember(member);
                link.setJoinedAt(LocalDateTime.now());
            }
            link.setActive(true);
            link.setRole(MinistryMemberRole.LEADER);
            memberships.save(link);
        }
    }

    private MinistryDTO details(MinistryEntity ministry) {
        var result = dtoConverter.toDTO(ministry, SUMMARY_FIELDS);
        result.members = memberships.findForMinistry(ministry.getId()).stream()
                .filter(MinistryBusinessService::isLeader)
                .map(link -> {
                    var leader = new MinistryMemberDTO();
                    leader.id = link.getId();
                    leader.active = link.isActive();
                    leader.role = link.getRole();
                    leader.joinedAt = link.getJoinedAt();
                    leader.personMember = new PersonMemberDTO();
                    leader.personMember.id = link.getPersonMember().getId();
                    leader.personMember.person = new PersonDTO();
                    leader.personMember.person.name = link.getPersonMember().getPerson().getName();
                    return leader;
                }).toList();
        return result;
    }

    private static Set<UUID> leaderIds(List<MinistryMemberDTO> leaders) {
        if (leaders == null) return null;
        var ids = new LinkedHashSet<UUID>();
        for (var leader : leaders) {
            if (leader == null || leader.personMember == null || leader.personMember.id == null) throw invalidLeader();
            ids.add(leader.personMember.id);
        }
        return ids;
    }

    private Set<UUID> activeAccessIdsFor(List<MinistryMemberDTO> leaders) {
        return leaders == null || leaders.isEmpty() ? Set.of() : activeAccessIds();
    }

    private Set<UUID> activeAccessIds() {
        var tenant = TenantContext.getCurrentTenant();
        entityManager.flush();
        entityManager.clear();
        try {
            migration.loadMigrateTenants("admin");
            TenantContext.setCurrentTenant("admin");
            schemas.switchSchema();
            return Set.copyOf(users.findActiveConfirmedAccessIds(tenant));
        } finally {
            entityManager.clear();
            TenantContext.setCurrentTenant(tenant);
            schemas.switchSchema();
        }
    }

    private static boolean isLeader(MinistryMemberEntity link) {
        return link.isActive() && link.getRole() == MinistryMemberRole.LEADER;
    }

    private static ServiceException invalidLeader() {
        return invalid("ministry_leader_access_required");
    }

    private static ServiceException invalid(String key) {
        return new ServiceException(HttpStatus.BAD_REQUEST, key);
    }

    private static ServiceException notFound() {
        return new ServiceException(HttpStatus.NOT_FOUND, "ministry_not_found");
    }
}
