package com.wms.inventory.stock.controller;

import com.wms.common.api.ApiResponse;
import com.wms.inventory.stock.dto.SkuAvailabilitySummary;
import com.wms.inventory.stock.dto.StockBlockRequest;
import com.wms.inventory.stock.dto.StockMovementRequest;
import com.wms.inventory.stock.dto.StockReservationRequest;
import com.wms.inventory.stock.model.InventoryBalance;
import com.wms.inventory.stock.model.InventoryTransaction;
import com.wms.inventory.stock.service.InventoryManagementService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.util.List;

@RestController
@RequestMapping("/api/v1/inventory")
@RequiredArgsConstructor
public class InventoryManagementController {

    private final InventoryManagementService inventoryService;

    @GetMapping("/balances")
    public ResponseEntity<ApiResponse<List<InventoryBalance>>> balances(
            @RequestParam(required = false) String skuCode,
            @RequestParam(required = false) String locationCode,
            @RequestParam(required = false) String lpn) {
        return ResponseEntity.ok(ApiResponse.ok(
                inventoryService.queryBalances(skuCode, locationCode, lpn), "Inventory balances retrieved"));
    }

    @GetMapping("/summary/{skuCode}")
    public ResponseEntity<ApiResponse<SkuAvailabilitySummary>> summary(@PathVariable String skuCode) {
        return ResponseEntity.ok(ApiResponse.ok(
                inventoryService.getSkuSummary(skuCode), "SKU availability summary retrieved"));
    }

    @GetMapping("/candidates/{skuCode}")
    public ResponseEntity<ApiResponse<List<InventoryBalance>>> allocationCandidates(
            @PathVariable String skuCode,
            @RequestParam(defaultValue = "FEFO") String strategy) {
        return ResponseEntity.ok(ApiResponse.ok(
                inventoryService.findAllocationCandidates(skuCode, strategy), "Allocation candidates retrieved"));
    }

    @GetMapping("/ledger")
    public ResponseEntity<ApiResponse<List<InventoryTransaction>>> ledger(
            @RequestParam(required = false) String skuCode,
            @RequestParam(required = false) String lpn) {
        return ResponseEntity.ok(ApiResponse.ok(
                inventoryService.queryLedger(skuCode, lpn), "Inventory transaction ledger retrieved"));
    }

    @PostMapping("/move")
    public ResponseEntity<ApiResponse<InventoryBalance>> move(@Valid @RequestBody StockMovementRequest request) {
        return ResponseEntity.ok(ApiResponse.ok(
                inventoryService.moveStock(request), "Inventory moved successfully"));
    }

    @PostMapping("/reserve")
    public ResponseEntity<ApiResponse<InventoryBalance>> reserve(@Valid @RequestBody StockReservationRequest request) {
        return ResponseEntity.ok(ApiResponse.ok(
                inventoryService.reserveStock(request), "Inventory reserved"));
    }

    @PostMapping("/release-reservation")
    public ResponseEntity<ApiResponse<InventoryBalance>> releaseReservation(
            @Valid @RequestBody StockReservationRequest request) {
        return ResponseEntity.ok(ApiResponse.ok(
                inventoryService.releaseReservation(request), "Inventory reservation released"));
    }

    @PostMapping("/block")
    public ResponseEntity<ApiResponse<InventoryBalance>> block(@Valid @RequestBody StockBlockRequest request) {
        return ResponseEntity.ok(ApiResponse.ok(
                inventoryService.blockStock(request), "Inventory blocked"));
    }

    @PostMapping("/unblock")
    public ResponseEntity<ApiResponse<InventoryBalance>> unblock(@Valid @RequestBody StockBlockRequest request) {
        return ResponseEntity.ok(ApiResponse.ok(
                inventoryService.unblockStock(request), "Inventory unblocked"));
    }
}