package com.wms.tenant.controller;

import com.wms.common.api.ApiResponse;
import com.wms.tenant.model.Tenant;
import com.wms.tenant.service.TenantService;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;
import java.util.List;

@RestController
@RequestMapping("/api/v1/tenants")
@RequiredArgsConstructor
public class TenantController {
    private final TenantService service;

    @PostMapping
    public ResponseEntity<ApiResponse<Tenant>> create(@RequestBody Tenant request) {
        return ResponseEntity.ok(ApiResponse.ok(service.create(request), "Tenant created successfully"));
    }

    @GetMapping
    public ResponseEntity<ApiResponse<List<Tenant>>> list() {
        return ResponseEntity.ok(ApiResponse.ok(service.findAllForCurrentTenant(), "Fetched tenant records"));
    }
}
