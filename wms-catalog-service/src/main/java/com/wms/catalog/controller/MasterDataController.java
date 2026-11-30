package com.wms.catalog.controller;

import com.wms.catalog.model.BusinessPartner;
import com.wms.catalog.model.SkuItem;
import com.wms.catalog.model.StorageLocation;
import com.wms.catalog.service.MasterDataService;
import com.wms.common.api.ApiResponse;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.util.List;

@RestController
@RequestMapping("/api/v1/catalog")
@RequiredArgsConstructor
public class MasterDataController {

    private final MasterDataService masterDataService;

    // --- SKU & UOM Endpoints ---
    @PostMapping("/skus/master")
    public ResponseEntity<ApiResponse<SkuItem>> createSku(@Valid @RequestBody SkuItem sku) {
        return ResponseEntity.ok(ApiResponse.ok(masterDataService.createSku(sku), "SKU Master created"));
    }

    @GetMapping("/skus/master")
    public ResponseEntity<ApiResponse<List<SkuItem>>> listSkus() {
        return ResponseEntity.ok(ApiResponse.ok(masterDataService.listSkus(), "SKUs retrieved"));
    }

    @GetMapping("/skus/master/{skuCode}")
    public ResponseEntity<ApiResponse<SkuItem>> getSku(@PathVariable String skuCode) {
        return ResponseEntity.ok(ApiResponse.ok(masterDataService.getSkuByCode(skuCode), "SKU details retrieved"));
    }

    // --- Storage Location (Bin) Endpoints ---
    @PostMapping("/locations")
    public ResponseEntity<ApiResponse<StorageLocation>> createLocation(@Valid @RequestBody StorageLocation location) {
        return ResponseEntity.ok(ApiResponse.ok(masterDataService.createLocation(location), "Storage location created"));
    }

    @GetMapping("/locations")
    public ResponseEntity<ApiResponse<List<StorageLocation>>> listLocations(
            @RequestParam(required = false) String warehouseId,
            @RequestParam(required = false) String locationType) {
        return ResponseEntity.ok(ApiResponse.ok(
                masterDataService.listLocations(warehouseId, locationType), "Locations retrieved"));
    }

    // --- Suppliers & Customers Endpoints ---
    @PostMapping("/partners")
    public ResponseEntity<ApiResponse<BusinessPartner>> createPartner(@Valid @RequestBody BusinessPartner partner) {
        return ResponseEntity.ok(ApiResponse.ok(masterDataService.createPartner(partner), "Business partner created"));
    }

    @GetMapping("/partners/{partnerType}")
    public ResponseEntity<ApiResponse<List<BusinessPartner>>> listPartners(@PathVariable String partnerType) {
        return ResponseEntity.ok(ApiResponse.ok(
                masterDataService.listPartnersByType(partnerType), "Partners retrieved"));
    }
}