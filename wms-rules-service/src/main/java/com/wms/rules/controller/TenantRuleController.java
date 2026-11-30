package com.wms.rules.controller;

import com.wms.common.api.ApiResponse;
import com.wms.rules.model.TenantRule;
import com.wms.rules.service.TenantRuleService;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;
import java.util.List;

@RestController
@RequestMapping("/api/v1/rules")
@RequiredArgsConstructor
public class TenantRuleController {
    private final TenantRuleService service;

    @PostMapping
    public ResponseEntity<ApiResponse<TenantRule>> create(@RequestBody TenantRule request) {
        return ResponseEntity.ok(ApiResponse.ok(service.create(request), "TenantRule created successfully"));
    }

    @GetMapping
    public ResponseEntity<ApiResponse<List<TenantRule>>> list() {
        return ResponseEntity.ok(ApiResponse.ok(service.findAllForCurrentTenant(), "Fetched tenant records"));
    }
}
