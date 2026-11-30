package com.wms.catalog.controller;

import com.wms.common.api.ApiResponse;
import com.wms.catalog.model.SkuItem;
import com.wms.catalog.service.SkuItemService;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;
import java.util.List;

@RestController
@RequestMapping("/api/v1/catalog/skus")
@RequiredArgsConstructor
public class SkuItemController {
    private final SkuItemService service;

    @PostMapping
    public ResponseEntity<ApiResponse<SkuItem>> create(@RequestBody SkuItem request) {
        return ResponseEntity.ok(ApiResponse.ok(service.create(request), "SkuItem created successfully"));
    }

    @GetMapping
    public ResponseEntity<ApiResponse<List<SkuItem>>> list() {
        return ResponseEntity.ok(ApiResponse.ok(service.findAllForCurrentTenant(), "Fetched tenant records"));
    }
}
