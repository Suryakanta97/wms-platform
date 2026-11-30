package com.wms.tenant.controller;

import com.wms.common.api.ApiResponse;
import com.wms.tenant.model.Warehouse;
import com.wms.tenant.service.WarehouseService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.util.List;

@RestController
@RequestMapping("/api/v1/tenants/warehouses")
@RequiredArgsConstructor
public class WarehouseController {

    private final WarehouseService warehouseService;

    @PostMapping
    public ResponseEntity<ApiResponse<Warehouse>> create(@Valid @RequestBody Warehouse warehouse) {
        return ResponseEntity.ok(ApiResponse.ok(warehouseService.createWarehouse(warehouse), "Warehouse registered"));
    }

    @GetMapping
    public ResponseEntity<ApiResponse<List<Warehouse>>> list() {
        return ResponseEntity.ok(ApiResponse.ok(warehouseService.getAllWarehouses(), "Warehouses fetched"));
    }
}