package com.smartverse.churchlitebackend.service.socialstock;

import com.smartverse.churchlitebackend.config.context.RequestUserContext;
import com.smartverse.churchlitebackend.dtos.SocialStockExitItemDTO;
import com.smartverse.churchlitebackend.endpoints.RegisterSocialStockAdjustmentInput;
import com.smartverse.churchlitebackend.endpoints.RegisterSocialStockEntryInput;
import com.smartverse.churchlitebackend.endpoints.RegisterSocialStockExitInput;
import com.smartverse.churchlitebackend.entities.SocialBeneficiaryEntity;
import com.smartverse.churchlitebackend.entities.SocialStockBatchEntity;
import com.smartverse.churchlitebackend.entities.SocialStockItemEntity;
import com.smartverse.churchlitebackend.entities.SocialStockMovementEntity;
import com.smartverse.churchlitebackend.enums.StockMovementReason;
import com.smartverse.churchlitebackend.enums.StockMovementType;
import com.smartverse.churchlitebackend.repository.socialstock.StockBeneficiaries;
import com.smartverse.churchlitebackend.repository.socialstock.StockBatches;
import com.smartverse.churchlitebackend.repository.socialstock.StockItems;
import com.smartverse.churchlitebackend.repository.socialstock.StockMovements;
import com.smartverse.churchlitebackend.repository.socialstock.StockSettings;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.HashSet;
import java.util.List;
import java.util.UUID;

import static com.smartverse.churchlitebackend.enums.StockMovementReason.*;
import static com.smartverse.churchlitebackend.enums.StockMovementType.*;
import static com.smartverse.churchlitebackend.repository.socialstock.StockSettings.SETTINGS_ID;
import static com.smartverse.churchlitebackend.service.socialstock.StockRules.*;

@Service
public class StockMovementService {
    private static final EnumSet<StockMovementReason> ENTRY_REASONS = EnumSet.of(DONATION, PURCHASE, CAMPAIGN);
    private static final EnumSet<StockMovementReason> EXIT_REASONS =
            EnumSet.of(BENEFICIARY_DELIVERY, BASKET_ASSEMBLY, FREE_DELIVERY, EXPIRATION);

    private final StockSettings settings;
    private final StockItems items;
    private final StockBatches batches;
    private final StockMovements movements;
    private final StockBeneficiaries beneficiaries;
    private final StockAlertService alerts;

    public StockMovementService(StockSettings settings, StockItems items, StockBatches batches,
                                StockMovements movements, StockBeneficiaries beneficiaries,
                                StockAlertService alerts) {
        this.settings = settings;
        this.items = items;
        this.batches = batches;
        this.movements = movements;
        this.beneficiaries = beneficiaries;
        this.alerts = alerts;
    }

    @Transactional
    public void entry(RegisterSocialStockEntryInput input) {
        if (!ENTRY_REASONS.contains(input.reasonType)) throw invalid("social_stock_reason_invalid");
        settings.lock(SETTINGS_ID);
        var details = details(input.quantity, input.movementDate, input.notes, IN, input.reasonType, null);
        if (details.quantity().signum() <= 0) throw invalid("social_stock_quantity_invalid");
        receive(requireItem(input.itemId), details, input.expirationDate);
    }

    @Transactional
    public void exit(RegisterSocialStockExitInput input) {
        if (!EXIT_REASONS.contains(input.reasonType)
                || (input.reasonType == BENEFICIARY_DELIVERY && input.beneficiaryId == null)
                || (input.reasonType == EXPIRATION && input.beneficiaryId != null)) {
            throw invalid("social_stock_reason_invalid");
        }
        if (input.reasonType == EXPIRATION && (input.batchId == null || input.items != null)) {
            throw invalid("social_stock_batch_invalid");
        }
        var exitItems = exitItems(input);
        var configuration = settings.lock(SETTINGS_ID);
        var beneficiary = input.beneficiaryId == null ? null : beneficiaries.lock(input.beneficiaryId)
                .filter(SocialBeneficiaryEntity::isActive).orElseThrow(() -> invalid("social_stock_beneficiary_invalid"));
        var type = input.reasonType == EXPIRATION ? EXPIRED_DISPOSAL : OUT;
        var affectedItems = new ArrayList<SocialStockItemEntity>(exitItems.size());
        for (var line : exitItems) {
            var item = requireItem(line.itemId);
            var details = details(line.quantity, input.movementDate, input.notes, type, input.reasonType, beneficiary);
            if (details.quantity().signum() <= 0) throw invalid("social_stock_quantity_invalid");
            withdraw(item, details, line.batchId);
            affectedItems.add(item);
        }
        alerts.afterExit(configuration, affectedItems);
    }

    private List<SocialStockExitItemDTO> exitItems(RegisterSocialStockExitInput input) {
        if (input.items == null) {
            var line = new SocialStockExitItemDTO();
            line.itemId = input.itemId;
            line.quantity = input.quantity;
            line.batchId = input.batchId;
            return List.of(line);
        }
        if (input.items.isEmpty() || input.itemId != null || input.quantity != null || input.batchId != null) {
            throw invalid("social_stock_exit_items_invalid");
        }
        var itemIds = new HashSet<UUID>();
        for (var line : input.items) {
            if (line == null || line.itemId == null) throw invalid("social_stock_item_invalid");
            if (!itemIds.add(line.itemId)) throw invalid("social_stock_exit_duplicate_item");
        }
        return input.items;
    }

    @Transactional
    public void adjust(RegisterSocialStockAdjustmentInput input) {
        var configuration = settings.lock(SETTINGS_ID);
        var details = details(input.quantity, input.movementDate, input.notes, ADJUSTMENT, INVENTORY_ADJUSTMENT, null);
        if (details.quantity().signum() == 0 || details.notes() == null) throw invalid("social_stock_adjustment_invalid");
        var item = requireItem(input.itemId);
        if (details.quantity().signum() > 0) {
            receive(item, details, input.expirationDate);
        } else {
            withdraw(item, details, input.batchId);
            alerts.afterExit(configuration, List.of(item));
        }
    }

    private void receive(SocialStockItemEntity item, MovementDetails details, LocalDate expires) {
        if (expires == null && item.isTracksExpiration()) throw invalid("social_stock_expiration_required");
        SocialStockBatchEntity batch = null;
        if (expires != null) {
            if (expires.isBefore(details.date())) throw invalid("social_stock_expiration_invalid");
            batch = new SocialStockBatchEntity();
            batch.setItem(item);
            batch.setExpirationDate(expires);
            batch.setInitialQuantity(details.quantity().doubleValue());
            batch.setRemainingQuantity(details.quantity().doubleValue());
            batch.setReceivedAt(LocalDateTime.now());
            batch.setSourceDescription(details.reason().name());
            batch = batches.save(batch);
        }
        item.setCurrentQuantity(positiveBalance(decimal(item.getCurrentQuantity()).add(details.quantity())));
        addMovement(item, batch, details, details.quantity());
    }

    private void withdraw(SocialStockItemEntity item, MovementDetails details, UUID batchId) {
        var remaining = details.quantity().abs();
        var balance = decimal(item.getCurrentQuantity());
        if (remaining.compareTo(balance) > 0) throw invalid("social_stock_insufficient_balance");

        var availableBatches = batches.findAvailableForItem(item.getId());
        var eligible = availableBatches.stream().filter(batch -> eligibleBatch(batch, details)).toList();
        if (batchId != null) {
            eligible = List.of(eligible.stream().filter(batch -> batchId.equals(batch.getId()))
                    .findFirst().orElseThrow(() -> invalid("social_stock_batch_invalid")));
            if (remaining.compareTo(decimal(eligible.getFirst().getRemainingQuantity())) > 0) {
                throw invalid("social_stock_insufficient_balance");
            }
        } else {
            var undated = balance.subtract(sumBatches(availableBatches));
            if (remaining.compareTo(sumBatches(eligible).add(undated)) > 0) {
                throw invalid("social_stock_insufficient_balance");
            }
        }

        for (var batch : eligible) {
            if (remaining.signum() == 0) break;
            var batchBalance = decimal(batch.getRemainingQuantity());
            var taken = batchBalance.min(remaining);
            batch.setRemainingQuantity(batchBalance.subtract(taken).doubleValue());
            addMovement(item, batch, details, signedWithdrawal(details, taken));
            remaining = remaining.subtract(taken);
        }
        if (remaining.signum() > 0) addMovement(item, null, details, signedWithdrawal(details, remaining));
        item.setCurrentQuantity(balance.subtract(details.quantity().abs()).doubleValue());
    }

    private boolean eligibleBatch(SocialStockBatchEntity batch, MovementDetails details) {
        return switch (details.type()) {
            case EXPIRED_DISPOSAL -> batch.getExpirationDate().isBefore(details.date());
            case ADJUSTMENT -> true;
            default -> !batch.getExpirationDate().isBefore(today());
        };
    }

    private BigDecimal sumBatches(List<SocialStockBatchEntity> batches) {
        return batches.stream().map(batch -> decimal(batch.getRemainingQuantity()))
                .reduce(BigDecimal.ZERO, BigDecimal::add);
    }

    private BigDecimal signedWithdrawal(MovementDetails details, BigDecimal amount) {
        return details.type() == ADJUSTMENT ? amount.negate() : amount;
    }

    private void addMovement(SocialStockItemEntity item, SocialStockBatchEntity batch,
                             MovementDetails details, BigDecimal amount) {
        var movement = new SocialStockMovementEntity();
        movement.setItem(item);
        movement.setBatch(batch);
        movement.setQuantity(amount.doubleValue());
        movement.setMovementDate(details.date());
        movement.setNotes(details.notes());
        movement.setMovementType(details.type());
        movement.setReasonType(details.reason());
        movement.setBeneficiary(details.beneficiary());
        movement.setCreatedByAccessId(RequestUserContext.getRequired());
        movements.save(movement);
    }

    private SocialStockItemEntity requireItem(UUID id) {
        if (id == null) throw invalid("social_stock_item_invalid");
        return items.lock(id).filter(SocialStockItemEntity::isActive)
                .orElseThrow(() -> invalid("social_stock_item_invalid"));
    }

    private MovementDetails details(Double amount, LocalDate date, String notes, StockMovementType type,
                                    StockMovementReason reason, SocialBeneficiaryEntity beneficiary) {
        if (date == null || date.isAfter(today())) throw invalid("social_stock_date_invalid");
        return new MovementDetails(quantity(amount), date, notes == null || notes.isBlank() ? null : notes.strip(),
                type, reason, beneficiary);
    }

    private record MovementDetails(BigDecimal quantity, LocalDate date, String notes, StockMovementType type,
                                   StockMovementReason reason, SocialBeneficiaryEntity beneficiary) {}
}
