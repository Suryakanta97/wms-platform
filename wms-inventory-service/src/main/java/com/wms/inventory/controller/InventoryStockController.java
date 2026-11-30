package com.wms.inventory.controller;

import com.wms.common.api.ApiResponse;
import com.wms.inventory.model.InventoryStock;
import com.wms.inventory.service.InventoryStockService;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;
import java.util.List;

@RestController
@RequestMapping("/api/v1/inventory")
@RequiredArgsConstructor
public class InventoryStockController {
    private final InventoryStockService service;

    @PostMapping
    public ResponseEntity<ApiResponse<InventoryStock>> create(@RequestBody InventoryStock request) {
        return ResponseEntity.ok(ApiResponse.ok(service.create(request), "InventoryStock created successfully"));
    }

    @GetMapping
    public ResponseEntity<ApiResponse<List<InventoryStock>>> list() {
        return ResponseEntity.ok(ApiResponse.ok(service.findAllForCurrentTenant(), "Fetched tenant records"));
    }
}
