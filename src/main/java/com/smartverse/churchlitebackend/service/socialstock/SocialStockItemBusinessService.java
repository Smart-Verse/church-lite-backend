package com.smartverse.churchlitebackend.service.socialstock;

import com.smartverse.churchlitebackend.dtos.SocialStockItemDTO;
import com.smartverse.churchlitebackend.entities.SocialStockItemEntity;
import com.smartverse.churchlitebackend.repositories.SocialStockCategoryRepository;
import com.smartverse.churchlitebackend.repository.socialstock.StockItems;
import com.smartverse.churchlitebackend.repository.socialstock.StockMovements;
import com.smartverse.churchlitebackend.services.SocialStockItemService;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.UUID;

import static com.smartverse.churchlitebackend.service.socialstock.StockRules.*;

@Service
public class SocialStockItemBusinessService extends SocialStockItemService {
    private final StockItems items;
    private final SocialStockCategoryRepository categories;
    private final StockMovements movements;

    public SocialStockItemBusinessService(StockItems items, SocialStockCategoryRepository categories,
                                         StockMovements movements) {
        this.items = items;
        this.categories = categories;
        this.movements = movements;
    }

    @Override
    @Transactional
    public SocialStockItemDTO save(SocialStockItemDTO input) {
        var item = new SocialStockItemEntity();
        item.setCurrentQuantity(0d);
        copyEditableFields(input, item);
        return dtoConverter.toDTO(items.save(item), null);
    }

    @Override
    @Transactional
    public SocialStockItemDTO update(SocialStockItemDTO input, UUID id) {
        var item = items.lock(id).orElseThrow(() -> invalid("social_stock_item_invalid"));
        copyEditableFields(input, item);
        return dtoConverter.toDTO(item, null);
    }

    @Override
    @Transactional
    public void delete(UUID id) {
        var item = items.lock(id).orElseThrow(() -> invalid("social_stock_item_invalid"));
        if (movements.existsByItem_Id(id)) throw invalid("social_stock_item_has_movements");
        items.delete(item);
    }

    private void copyEditableFields(SocialStockItemDTO input, SocialStockItemEntity item) {
        var minimum = quantity(input.minimumQuantity);
        if (minimum.signum() < 0 || input.name == null || input.name.isBlank() || input.name.length() > 255
                || input.unit == null || input.category == null || input.category.id == null) {
            throw invalid("social_stock_item_invalid");
        }
        var category = categories.findById(input.category.id)
                .orElseThrow(() -> invalid("social_stock_category_invalid"));
        item.setCategory(category);
        item.setName(input.name.strip());
        item.setUnit(input.unit);
        item.setMinimumQuantity(minimum.doubleValue());
        item.setTracksExpiration(input.tracksExpiration);
        item.setPublishToSocialWhenLow(input.publishToSocialWhenLow);
        item.setNotes(input.notes);
        item.setActive(input.active);
    }
}
