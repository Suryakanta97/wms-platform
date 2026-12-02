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
import java.util.Map;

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

    @PostMapping("/balances/lottables")
    public ResponseEntity<ApiResponse<InventoryBalance>> updateBalanceLottables(
            @RequestBody Map<String, Object> body) {
        String locationCode = String.valueOf(body.get("locationCode"));
        String lpn = String.valueOf(body.get("lpn"));
        String skuCode = String.valueOf(body.get("skuCode"));
        String lotNumber = String.valueOf(body.getOrDefault("lotNumber", "NONE"));

        Map<String, Object> lottables = new java.util.LinkedHashMap<>();
        if (body.get("lottables") instanceof Map<?, ?> rawMap) {
            rawMap.forEach((k, v) -> lottables.put(String.valueOf(k), v));
        }

        return ResponseEntity.ok(ApiResponse.ok(
                inventoryService.updateBalanceLottables(locationCode, lpn, skuCode, lotNumber, lottables),
                "15-Lottable attributes updated on inventory balance"));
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

    @PostMapping("/receipts/inbound")
    public ResponseEntity<ApiResponse<InventoryBalance>> bookInboundReceipt(
            @RequestBody Map<String, Object> body) {
        String sourceDocType = String.valueOf(body.getOrDefault("sourceDocType", "GRN"));
        String sourceDocNumber = String.valueOf(body.getOrDefault("sourceDocNumber", "GRN-DIRECT"));
        String ownerCustomerCode = body.get("ownerCustomerCode") != null
                ? String.valueOf(body.get("ownerCustomerCode"))
                : null;
        String locationCode = String.valueOf(body.get("locationCode"));
        String lpn = String.valueOf(body.get("lpn"));
        String skuCode = String.valueOf(body.get("skuCode"));
        String uom = String.valueOf(body.getOrDefault("uom", "EACH"));
        String lotNumber = String.valueOf(body.getOrDefault("lotNumber", "NONE"));

        java.time.LocalDate expiryDate = null;
        if (body.get("expiryDate") != null && !String.valueOf(body.get("expiryDate")).isBlank()
                && !"null".equalsIgnoreCase(String.valueOf(body.get("expiryDate")))) {
            expiryDate = java.time.LocalDate.parse(String.valueOf(body.get("expiryDate")));
        }

        double goodQty = body.get("goodQty") != null ? Double.parseDouble(String.valueOf(body.get("goodQty"))) : 0.0;
        double damagedQty = body.get("damagedQty") != null ? Double.parseDouble(String.valueOf(body.get("damagedQty"))) : 0.0;
        String disposition = String.valueOf(body.getOrDefault("dispositionStatus", "READY_FOR_PUTAWAY"));
        String performedBy = String.valueOf(body.getOrDefault("performedBy", "OP_RCV_01"));

        Map<String, Object> lottables = new java.util.LinkedHashMap<>();
        if (body.get("lottables") instanceof Map<?, ?> rawMap) {
            rawMap.forEach((k, v) -> lottables.put(String.valueOf(k), v));
        }

        InventoryBalance saved = inventoryService.bookInboundReceipt(
                sourceDocType, sourceDocNumber, ownerCustomerCode, locationCode, lpn, skuCode, uom,
                lotNumber, expiryDate, goodQty, damagedQty, disposition, performedBy, lottables
        );
        return ResponseEntity.ok(ApiResponse.ok(saved, "Inbound receipt booked with 15-Lottable metadata"));
    }
}