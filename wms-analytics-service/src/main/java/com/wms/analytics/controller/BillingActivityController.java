package com.wms.analytics.controller;

import com.wms.common.api.ApiResponse;
import com.wms.analytics.model.BillingActivity;
import com.wms.analytics.service.BillingActivityService;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;
import java.util.List;

@RestController
@RequestMapping("/api/v1/analytics/billing")
@RequiredArgsConstructor
public class BillingActivityController {
    private final BillingActivityService service;

    @PostMapping
    public ResponseEntity<ApiResponse<BillingActivity>> create(@RequestBody BillingActivity request) {
        return ResponseEntity.ok(ApiResponse.ok(service.create(request), "BillingActivity created successfully"));
    }

    @GetMapping
    public ResponseEntity<ApiResponse<List<BillingActivity>>> list() {
        return ResponseEntity.ok(ApiResponse.ok(service.findAllForCurrentTenant(), "Fetched tenant records"));
    }
}
