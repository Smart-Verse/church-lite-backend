package com.smartverse.churchlitebackend.service.socialstock;

import com.smartverse.churchlitebackend.dtos.SocialStockSettingsDTO;
import com.smartverse.churchlitebackend.repository.socialstock.StockSettings;
import com.smartverse.churchlitebackend.services.SocialStockSettingsService;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.UUID;

import static com.smartverse.churchlitebackend.service.socialstock.StockRules.invalid;
import static com.smartverse.churchlitebackend.repository.socialstock.StockSettings.SETTINGS_ID;

@Service
public class SocialStockSettingsBusinessService extends SocialStockSettingsService {
    private final StockSettings settings;
    private final StockAuthorService authors;

    public SocialStockSettingsBusinessService(StockSettings settings, StockAuthorService authors) {
        this.settings = settings;
        this.authors = authors;
    }

    @Override
    @Transactional
    public SocialStockSettingsDTO save(SocialStockSettingsDTO input) {
        return update(input, SETTINGS_ID);
    }

    @Override
    @Transactional
    public SocialStockSettingsDTO update(SocialStockSettingsDTO input, UUID id) {
        if (!SETTINGS_ID.equals(id) || input.expirationWarningDays == null || input.expirationWarningDays < 0
                || input.expirationWarningDays > 365 || input.autoPublishCooldownHours == null
                || input.autoPublishCooldownHours < 1 || input.autoPublishCooldownHours > 8760
                || input.autoPublishTemplate == null || input.autoPublishTemplate.isBlank()
                || input.autoPublishTemplate.length() > 3000) {
            throw invalid("social_stock_settings_invalid");
        }
        if ((input.autoPublishSocialFeed || input.autoPublishAuthorAccessId != null)
                && !authors.isEligible(input.autoPublishAuthorAccessId)) {
            throw invalid("social_stock_author_invalid");
        }

        var stored = settings.lock(SETTINGS_ID);
        stored.setExpirationWarningDays(input.expirationWarningDays);
        stored.setShowNeedsInMemberPortal(input.showNeedsInMemberPortal);
        stored.setAutoPublishSocialFeed(input.autoPublishSocialFeed);
        stored.setAutoPublishCooldownHours(input.autoPublishCooldownHours);
        stored.setAutoPublishTemplate(input.autoPublishTemplate);
        stored.setAutoPublishAuthorAccessId(input.autoPublishAuthorAccessId);
        return dtoConverter.toDTO(stored, null);
    }

    @Override
    @Transactional
    public void delete(UUID id) {
        throw invalid("social_stock_settings_invalid");
    }
}
