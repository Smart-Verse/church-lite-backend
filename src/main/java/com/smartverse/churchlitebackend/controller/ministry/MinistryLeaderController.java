package com.smartverse.churchlitebackend.controller.ministry;

import com.smartverse.churchlitebackend.endpoints.GetEligibleMinistryLeaders;
import com.smartverse.churchlitebackend.endpoints.GetEligibleMinistryLeadersOutput;
import com.smartverse.churchlitebackend.service.ministry.MinistryBusinessService;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.RestController;

@RestController
public class MinistryLeaderController implements GetEligibleMinistryLeaders {
    private final MinistryBusinessService ministries;

    public MinistryLeaderController(MinistryBusinessService ministries) {
        this.ministries = ministries;
    }

    @Override
    public ResponseEntity<GetEligibleMinistryLeadersOutput> getEligibleMinistryLeaders(String search) {
        var output = new GetEligibleMinistryLeadersOutput();
        output.members = ministries.searchEligibleLeaders(search);
        return ResponseEntity.ok(output);
    }
}
