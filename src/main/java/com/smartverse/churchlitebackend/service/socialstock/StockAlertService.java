package com.smartverse.churchlitebackend.service.socialstock;

import com.smartverse.churchlitebackend.authorization.tenant.TenantContext;
import com.smartverse.churchlitebackend.entities.ChurchConfigurationEntity;
import com.smartverse.churchlitebackend.entities.SocialStockItemEntity;
import com.smartverse.churchlitebackend.entities.SocialStockOutboxEntity;
import com.smartverse.churchlitebackend.entities.SocialStockSettingsEntity;
import com.smartverse.churchlitebackend.repositories.ChurchConfigurationRepository;
import com.smartverse.churchlitebackend.repository.socialstock.StockItems;
import com.smartverse.churchlitebackend.repository.socialstock.StockOutbox;
import com.smartverse.churchlitebackend.repository.socialstock.StockSettings;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.List;

import static com.smartverse.churchlitebackend.repository.socialstock.StockSettings.SETTINGS_ID;
import static com.smartverse.churchlitebackend.service.socialstock.StockRules.invalid;

@Service
public class StockAlertService {
    private final StockItems items;
    private final StockSettings settings;
    private final StockAuthorService authors;
    private final StockOutbox outbox;
    private final ChurchConfigurationRepository churches;
    private final ApplicationEventPublisher events;

    public StockAlertService(StockItems items, StockSettings settings, StockAuthorService authors,
                             StockOutbox outbox, ChurchConfigurationRepository churches,
                             ApplicationEventPublisher events) {
        this.items = items;
        this.settings = settings;
        this.authors = authors;
        this.outbox = outbox;
        this.churches = churches;
        this.events = events;
    }

    @Transactional(readOnly = true)
    public String preview() {
        var configuration = settings.findById(SETTINGS_ID).orElseThrow();
        var needs = items.findNeeds();
        return needs.isEmpty() ? "" : render(configuration, needs);
    }

    @Transactional
    public void publishNow(String expectedContent) {
        var configuration = settings.lock(SETTINGS_ID);
        if (expectedContent == null || !enqueue(configuration, expectedContent)) throw invalid("social_stock_alert_unavailable");
    }

    void afterExit(SocialStockSettingsEntity configuration, List<SocialStockItemEntity> affectedItems) {
        if (!configuration.isAutoPublishSocialFeed()) return;
        var threshold = LocalDateTime.now().minusHours(configuration.getAutoPublishCooldownHours());
        if (affectedItems.stream().anyMatch(item -> item.isPublishToSocialWhenLow()
                && item.getCurrentQuantity() <= item.getMinimumQuantity()
                && (item.getLastSocialAlertAt() == null || !item.getLastSocialAlertAt().isAfter(threshold)))) {
            enqueue(configuration, null);
        }
    }

    private boolean enqueue(SocialStockSettingsEntity configuration, String expectedContent) {
        var author = configuration.getAutoPublishAuthorAccessId();
        if (!authors.isEligible(author)) return false;

        var needs = items.findNeeds();
        if (needs.isEmpty()) return false;

        var content = render(configuration, needs);
        if (expectedContent != null && !expectedContent.equals(content)) throw invalid("social_stock_preview_changed");
        var now = LocalDateTime.now();
        var message = new SocialStockOutboxEntity();
        message.setAuthorAccessId(author);
        message.setContent(content);
        message.setOccurredAt(now);
        outbox.save(message);
        needs.forEach(item -> item.setLastSocialAlertAt(now));
        events.publishEvent(new StockAlertQueued(TenantContext.getCurrentTenant()));
        return true;
    }

    private String render(SocialStockSettingsEntity configuration, List<SocialStockItemEntity> needs) {
        String church = churches.findAll().stream().findFirst()
                .map(ChurchConfigurationEntity::getName).orElse("Igreja");
        String template = configuration.getAutoPublishTemplate();
        var list = new StringBuilder();
        for (var item : needs) {
            var name = item.getName().replaceAll("[\\r\\n]+", " ");
            if (list.length() + name.length() > 2500) {
                list.append("…");
                break;
            }
            list.append("• ").append(name).append('\n');
        }
        var body = template.replace("{{igreja}}", church);
        var content = body.contains("{{itens}}")
                ? body.replace("{{itens}}", list.toString().strip())
                : body.strip() + "\n\n" + list.toString().strip();
        return content.length() > 3000 ? content.substring(0, 2999) + "…" : content;
    }

    public record StockAlertQueued(String tenant) {}
}
