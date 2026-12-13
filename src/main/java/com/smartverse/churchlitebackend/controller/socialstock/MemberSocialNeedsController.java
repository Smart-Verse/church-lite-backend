package com.smartverse.churchlitebackend.controller.socialstock;

import com.smartverse.churchlitebackend.endpoints.GetMemberSocialNeeds;
import com.smartverse.churchlitebackend.endpoints.GetMemberSocialNeedsOutput;
import com.smartverse.churchlitebackend.service.socialstock.StockQueryService;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.RestController;

@RestController
public class MemberSocialNeedsController implements GetMemberSocialNeeds {
    private final StockQueryService stock;

    public MemberSocialNeedsController(StockQueryService stock) {
        this.stock = stock;
    }

    @Override
    public ResponseEntity<GetMemberSocialNeedsOutput> getMemberSocialNeeds() {
        return ResponseEntity.ok(stock.memberNeeds());
    }
}
