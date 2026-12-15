package com.smartverse.churchlitebackend.service.agenda;

import com.smartverse.churchlitebackend.authorization.tenant.TenantContext;
import com.smartverse.churchlitebackend.config.database.TenantSchemaInterceptor;
import com.smartverse.churchlitebackend.config.migration.DBMigration;
import jakarta.persistence.EntityManager;
import org.springframework.stereotype.Component;

import java.util.function.Supplier;

@Component
public class AgendaTenants {
    private final EntityManager entityManager;
    private final DBMigration migration;
    private final TenantSchemaInterceptor schemas;

    public AgendaTenants(EntityManager entityManager, DBMigration migration, TenantSchemaInterceptor schemas) {
        this.entityManager = entityManager;
        this.migration = migration;
        this.schemas = schemas;
    }

    public <T> T inSchema(String tenant, Supplier<T> action) {
        var original = TenantContext.getCurrentTenant();
        if (tenant.equalsIgnoreCase(original)) return action.get();
        entityManager.flush();
        entityManager.clear();
        migration.loadMigrateTenants(tenant);
        try {
            TenantContext.setCurrentTenant(tenant);
            schemas.switchSchema();
            var result = action.get();
            entityManager.flush();
            return result;
        } finally {
            entityManager.clear();
            TenantContext.setCurrentTenant(original);
            schemas.switchSchema();
        }
    }
}
