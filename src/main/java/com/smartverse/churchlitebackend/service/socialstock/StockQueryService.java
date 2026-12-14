package com.smartverse.churchlitebackend.service.socialstock;

import com.smartverse.churchlitebackend.authorization.exception.ServiceException;
import com.smartverse.churchlitebackend.config.context.RequestUserContext;
import com.smartverse.churchlitebackend.converters.SocialStockBatchDTOConverter;
import com.smartverse.churchlitebackend.converters.SocialStockItemDTOConverter;
import com.smartverse.churchlitebackend.converters.SocialStockMovementDTOConverter;
import com.smartverse.churchlitebackend.dtos.SocialNeedDTO;
import com.smartverse.churchlitebackend.endpoints.GetMemberSocialNeedsOutput;
import com.smartverse.churchlitebackend.endpoints.GetSocialStockDashboardOutput;
import com.smartverse.churchlitebackend.endpoints.GetSocialStockMovementsInput;
import com.smartverse.churchlitebackend.endpoints.GetSocialStockMovementsOutput;
import com.smartverse.churchlitebackend.entities.SocialStockItemEntity;
import com.smartverse.churchlitebackend.enums.StockAlertLevel;
import com.smartverse.churchlitebackend.repository.socialstock.StockBatches;
import com.smartverse.churchlitebackend.repository.socialstock.StockItems;
import com.smartverse.churchlitebackend.repository.socialstock.StockMembers;
import com.smartverse.churchlitebackend.repository.socialstock.StockMovements;
import com.smartverse.churchlitebackend.repository.socialstock.StockSettings;
import org.springframework.data.domain.PageRequest;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDate;
import java.util.List;

import static com.smartverse.churchlitebackend.repository.socialstock.StockSettings.SETTINGS_ID;
import static com.smartverse.churchlitebackend.service.socialstock.StockRules.*;

@Service
public class StockQueryService {
    private final StockSettings settings;
    private final StockItems items;
    private final StockBatches batches;
    private final StockMovements movements;
    private final StockMembers members;
    private final SocialStockItemDTOConverter itemConverter;
    private final SocialStockBatchDTOConverter batchConverter;
    private final SocialStockMovementDTOConverter movementConverter;

    public StockQueryService(StockSettings settings, StockItems items, StockBatches batches, StockMovements movements,
                             StockMembers members, SocialStockItemDTOConverter itemConverter,
                             SocialStockBatchDTOConverter batchConverter, SocialStockMovementDTOConverter movementConverter) {
        this.settings = settings;
        this.items = items;
        this.batches = batches;
        this.movements = movements;
        this.members = members;
        this.itemConverter = itemConverter;
        this.batchConverter = batchConverter;
        this.movementConverter = movementConverter;
    }

    @Transactional(readOnly = true)
    public GetSocialStockDashboardOutput dashboard() {
        var configuration = settings.findById(SETTINGS_ID).orElseThrow();
        var catalog = items.findAllByActiveTrueOrderByNameAsc();
        var lots = batches.findAvailable();
        var today = today();
        var horizon = today.plusDays(configuration.getExpirationWarningDays());
        var output = new GetSocialStockDashboardOutput();
        output.items = itemConverter.toDTO(catalog, null);
        output.batches = batchConverter.toDTO(lots, null);
        output.outOfStock = (int) catalog.stream().filter(item -> item.getCurrentQuantity() == 0).count();
        output.low = (int) catalog.stream().filter(item -> item.getCurrentQuantity() > 0
                && item.getCurrentQuantity() <= item.getMinimumQuantity()).count();
        output.expired = (int) lots.stream().filter(batch -> batch.getExpirationDate().isBefore(today)).count();
        output.expiring = (int) lots.stream().filter(batch -> !batch.getExpirationDate().isBefore(today)
                && !batch.getExpirationDate().isAfter(horizon)).count();
        output.expirationWarningDays = configuration.getExpirationWarningDays();
        return output;
    }

    @Transactional(readOnly = true)
    public GetSocialStockMovementsOutput history(GetSocialStockMovementsInput input) {
        var start = input.startDate == null ? LocalDate.of(1, 1, 1) : input.startDate;
        var end = input.endDate == null ? today() : input.endDate;
        if (end.isBefore(start)) throw invalid("social_stock_date_invalid");
        var size = input.size == null ? 25 : Math.clamp(input.size, 1, 100);
        var offset = input.offset == null ? 0 : Math.max(input.offset, 0);
        var search = input.search == null ? "" : input.search.strip();
        var page = movements.search(input.itemId, input.beneficiaryId, input.movementType,
                start, end, search, PageRequest.of(offset, size));
        var output = new GetSocialStockMovementsOutput();
        output.movements = movementConverter.toDTO(page.getContent(), null);
        output.total = page.getTotalElements();
        return output;
    }

    @Transactional(readOnly = true)
    public GetMemberSocialNeedsOutput memberNeeds() {
        if (!members.existsByAccessUserHash(RequestUserContext.getRequired())) {
            throw new ServiceException(HttpStatus.FORBIDDEN, "member_portal_access_not_linked");
        }
        var output = new GetMemberSocialNeedsOutput();
        output.enabled = settings.findById(SETTINGS_ID).orElseThrow().isShowNeedsInMemberPortal();
        output.items = output.enabled ? items.findNeeds().stream().map(this::memberItem).toList() : List.of();
        return output;
    }

    private SocialNeedDTO memberItem(SocialStockItemEntity item) {
        var dto = new SocialNeedDTO();
        dto.id = item.getId();
        dto.name = item.getName();
        dto.categoryName = item.getCategory().getName();
        dto.unit = item.getUnit();
        dto.alertLevel = item.getCurrentQuantity() == 0 ? StockAlertLevel.OUT_OF_STOCK : StockAlertLevel.LOW;
        dto.missingQuantity = decimal(item.getMinimumQuantity()).subtract(decimal(item.getCurrentQuantity()))
                .doubleValue();
        return dto;
    }
}
