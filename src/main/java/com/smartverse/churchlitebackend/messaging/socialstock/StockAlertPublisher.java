package com.smartverse.churchlitebackend.messaging.socialstock;

import com.smartverse.churchlitebackend.authorization.tenant.TenantContext;
import com.smartverse.churchlitebackend.config.database.TenantSchemaInterceptor;
import com.smartverse.churchlitebackend.config.migration.DBMigration;
import com.smartverse.churchlitebackend.config.security.repository.AuthenticationRepository;
import com.smartverse.churchlitebackend.dtos.SocialStockAlertEventDTO;
import com.smartverse.churchlitebackend.messaging.pub.SocialStockAlertPub;
import com.smartverse.churchlitebackend.repository.socialstock.StockOutbox;
import com.smartverse.churchlitebackend.service.socialstock.StockAlertService.StockAlertQueued;
import jakarta.persistence.EntityManager;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.amqp.rabbit.core.RabbitTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.event.TransactionalEventListener;
import org.springframework.transaction.support.TransactionTemplate;

import java.util.List;
import java.util.function.Supplier;

@Component
public class StockAlertPublisher {
    private static final Logger log = LoggerFactory.getLogger(StockAlertPublisher.class);

    private final StockOutbox outbox;
    private final SocialStockAlertPub publisher;
    private final RabbitTemplate rabbit;
    private final DBMigration migration;
    private final TenantSchemaInterceptor schemas;
    private final AuthenticationRepository users;
    private final EntityManager entityManager;
    private final TransactionTemplate transaction;

    public StockAlertPublisher(StockOutbox outbox, SocialStockAlertPub publisher, RabbitTemplate rabbit,
                               DBMigration migration, TenantSchemaInterceptor schemas, AuthenticationRepository users,
                               EntityManager entityManager, PlatformTransactionManager transactionManager) {
        this.outbox = outbox;
        this.publisher = publisher;
        this.rabbit = rabbit;
        this.migration = migration;
        this.schemas = schemas;
        this.users = users;
        this.entityManager = entityManager;
        this.transaction = new TransactionTemplate(transactionManager);
        transaction.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
    }

    @TransactionalEventListener
    public void deliverAfterCommit(StockAlertQueued event) {
        deliver(event.tenant());
    }

    @Scheduled(fixedDelayString = "${social-stock.outbox-delay-ms:60000}",
            initialDelayString = "${social-stock.outbox-delay-ms:60000}")
    public void retry() {
        List<String> tenants = inTenant("admin", users::findActiveTenantNames);
        tenants.stream().filter(tenant -> !tenant.isBlank() && !tenant.equalsIgnoreCase("admin"))
                .forEach(this::deliver);
    }

    private void deliver(String tenant) {
        try {
            for (int i = 0; i < 20 && Boolean.TRUE.equals(inTenant(tenant, () -> publishNext(tenant))); i++) {
                // Each confirmed message commits independently.
            }
        } catch (RuntimeException exception) {
            log.warn("social_stock_alert_delivery_deferred tenant={} reason={}", tenant,
                    exception.getClass().getSimpleName());
        }
    }

    private boolean publishNext(String tenant) {
        var pending = outbox.lockNext();
        if (pending.isEmpty()) return false;
        var message = pending.get();
        var event = new SocialStockAlertEventDTO();
        event.eventId = message.getId();
        event.tenant = tenant;
        event.authorAccessId = message.getAuthorAccessId();
        event.content = message.getContent();
        event.occurredAt = message.getOccurredAt();
        rabbit.invoke(operations -> {
            publisher.publish(event);
            operations.waitForConfirmsOrDie(5000);
            return null;
        });
        outbox.delete(message);
        return true;
    }

    private <T> T inTenant(String tenant, Supplier<T> operation) {
        var previous = TenantContext.getCurrentTenant();
        try {
            migration.loadMigrateTenants(tenant);
            TenantContext.setCurrentTenant(tenant);
            return transaction.execute(status -> {
                entityManager.clear();
                schemas.switchSchema();
                return operation.get();
            });
        } finally {
            TenantContext.setCurrentTenant(previous);
        }
    }
}
