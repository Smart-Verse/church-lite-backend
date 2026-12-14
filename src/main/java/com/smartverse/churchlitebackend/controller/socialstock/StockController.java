package com.smartverse.churchlitebackend.controller.socialstock;

import com.smartverse.churchlitebackend.endpoints.*;
import com.smartverse.churchlitebackend.enums.StockMovementType;
import java.time.LocalDate;
import java.util.UUID;
import com.smartverse.churchlitebackend.service.socialstock.StockAlertService;
import com.smartverse.churchlitebackend.service.socialstock.StockAuthorService;
import com.smartverse.churchlitebackend.service.socialstock.StockMovementService;
import com.smartverse.churchlitebackend.service.socialstock.StockQueryService;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.RestController;

@RestController
public class StockController implements GetSocialStockDashboard, GetSocialStockMovements, GetSocialStockAuthors, GetSocialStockAlertPreview, PublishSocialStockAlertNow, RegisterSocialStockEntry, RegisterSocialStockExit, RegisterSocialStockAdjustment {
    private final StockQueryService queries;
    private final StockMovementService movements;
    private final StockAlertService alerts;
    private final StockAuthorService authors;

    public StockController(StockQueryService queries, StockMovementService movements, StockAlertService alerts,
                           StockAuthorService authors) {
        this.queries = queries;
        this.movements = movements;
        this.alerts = alerts;
        this.authors = authors;
    }

    @Override
    public ResponseEntity<GetSocialStockDashboardOutput> getSocialStockDashboard() {
        return ResponseEntity.ok(queries.dashboard());
    }

    @Override
    public ResponseEntity<GetSocialStockMovementsOutput> getSocialStockMovements(
            String search, Integer offset, Integer size, LocalDate endDate, LocalDate startDate, StockMovementType movementType,
            UUID beneficiaryId, UUID itemId) {
        var input = new GetSocialStockMovementsInput();
        input.search = search;
        input.offset = offset;
        input.size = size;
        input.endDate = endDate;
        input.startDate = startDate;
        input.movementType = movementType;
        input.beneficiaryId = beneficiaryId;
        input.itemId = itemId;
        return ResponseEntity.ok(queries.history(input));
    }

    @Override
    public ResponseEntity<GetSocialStockAuthorsOutput> getSocialStockAuthors(String search) {
        var output = new GetSocialStockAuthorsOutput();
        output.authors = authors.search(search);
        return ResponseEntity.ok(output);
    }

    @Override
    public ResponseEntity<GetSocialStockAlertPreviewOutput> getSocialStockAlertPreview() {
        var output = new GetSocialStockAlertPreviewOutput();
        output.content = alerts.preview();
        return ResponseEntity.ok(output);
    }

    @Override
    public ResponseEntity<PublishSocialStockAlertNowOutput> publishSocialStockAlertNow(PublishSocialStockAlertNowInput input) {
        alerts.publishNow(input.expectedContent);
        var output = new PublishSocialStockAlertNowOutput();
        output.queued = true;
        return ResponseEntity.ok(output);
    }

    @Override
    public ResponseEntity<RegisterSocialStockEntryOutput> registerSocialStockEntry(RegisterSocialStockEntryInput input) {
        movements.entry(input);
        var output = new RegisterSocialStockEntryOutput();
        output.registered = true;
        return ResponseEntity.ok(output);
    }

    @Override
    public ResponseEntity<RegisterSocialStockExitOutput> registerSocialStockExit(RegisterSocialStockExitInput input) {
        movements.exit(input);
        var output = new RegisterSocialStockExitOutput();
        output.registered = true;
        return ResponseEntity.ok(output);
    }

    @Override
    public ResponseEntity<RegisterSocialStockAdjustmentOutput> registerSocialStockAdjustment(RegisterSocialStockAdjustmentInput input) {
        movements.adjust(input);
        var output = new RegisterSocialStockAdjustmentOutput();
        output.registered = true;
        return ResponseEntity.ok(output);
    }
}
