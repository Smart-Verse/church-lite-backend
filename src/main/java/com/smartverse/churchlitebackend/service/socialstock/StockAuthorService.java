package com.smartverse.churchlitebackend.service.socialstock;

import com.smartverse.churchlitebackend.authorization.tenant.TenantContext;
import com.smartverse.churchlitebackend.config.database.TenantSchemaInterceptor;
import com.smartverse.churchlitebackend.config.migration.DBMigration;
import com.smartverse.churchlitebackend.config.security.model.UserSupplierEntity;
import com.smartverse.churchlitebackend.config.security.repository.AuthenticationRepository;
import com.smartverse.churchlitebackend.dtos.SocialStockAuthorDTO;
import com.smartverse.churchlitebackend.repository.socialstock.StockMembers;
import jakarta.persistence.EntityManager;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.UUID;
import java.util.function.Supplier;

@Service
public class StockAuthorService {
    private final StockMembers members;
    private final AuthenticationRepository users;
    private final DBMigration migration;
    private final TenantSchemaInterceptor schemas;
    private final EntityManager entityManager;

    public StockAuthorService(StockMembers members, AuthenticationRepository users, DBMigration migration,
                              TenantSchemaInterceptor schemas, EntityManager entityManager) {
        this.members = members;
        this.users = users;
        this.migration = migration;
        this.schemas = schemas;
        this.entityManager = entityManager;
    }

    @Transactional
    public List<SocialStockAuthorDTO> search(String text) {
        var tenant = TenantContext.getCurrentTenant();
        var ids = members.findLinkedAccessIds();
        if (ids.isEmpty()) return List.of();
        var search = text == null ? "" : text.strip().toLowerCase(Locale.ROOT);
        return inAdmin(() -> users.findAllById(ids).stream()
                .filter(user -> eligible(user, tenant))
                .filter(user -> user.getName().toLowerCase(Locale.ROOT).contains(search))
                .sorted(Comparator.comparing(UserSupplierEntity::getName, String.CASE_INSENSITIVE_ORDER))
                .limit(30)
                .map(user -> {
                    var dto = new SocialStockAuthorDTO();
                    dto.id = user.getId();
                    dto.name = user.getName();
                    return dto;
                })
                .toList());
    }

    boolean isEligible(UUID accessId) {
        if (accessId == null || !members.existsByAccessUserHash(accessId)) return false;
        var tenant = TenantContext.getCurrentTenant();
        return inAdmin(() -> users.findById(accessId).filter(user -> eligible(user, tenant)).isPresent());
    }

    private boolean eligible(UserSupplierEntity user, String tenant) {
        return user.isActive() && user.isUserConfirm() && tenant.equalsIgnoreCase(user.getTenant());
    }

    private <T> T inAdmin(Supplier<T> query) {
        var tenant = TenantContext.getCurrentTenant();
        entityManager.flush();
        entityManager.clear();
        try {
            migration.loadMigrateTenants("admin");
            TenantContext.setCurrentTenant("admin");
            schemas.switchSchema();
            return query.get();
        } finally {
            entityManager.clear();
            TenantContext.setCurrentTenant(tenant);
            schemas.switchSchema();
        }
    }
}
