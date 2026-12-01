package com.wms.shipping.staging.controller;

import com.wms.common.api.ApiResponse;
import com.wms.shipping.staging.dto.ConsolidatePalletInStageRequest;
import com.wms.shipping.staging.dto.CreateStagingManifestRequest;
import com.wms.shipping.staging.dto.ScanStageUnitRequest;
import com.wms.shipping.staging.model.StagingLaneManifest;
import com.wms.shipping.staging.service.ShipmentStagingService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/api/v1/shipping/staging")
@RequiredArgsConstructor
public class ShipmentStagingController {

    private final ShipmentStagingService stagingService;

    @PostMapping("/manifests")
    public ResponseEntity<ApiResponse<StagingLaneManifest>> createOrAppend(
            @Valid @RequestBody CreateStagingManifestRequest request) {
        return ResponseEntity.ok(ApiResponse.ok(
                stagingService.createOrAppendStagingManifest(request), "Staging manifest updated"));
    }

    @GetMapping("/manifests")
    public ResponseEntity<ApiResponse<List<StagingLaneManifest>>> list(
            @RequestParam(required = false) String status,
            @RequestParam(required = false) String stagingLocationCode,
            @RequestParam(required = false) String dockDoorCode) {
        return ResponseEntity.ok(ApiResponse.ok(
                stagingService.listStagingManifests(status, stagingLocationCode, dockDoorCode),
                "Staging manifests retrieved"));
    }

    @GetMapping("/manifests/{stagingNumber}")
    public ResponseEntity<ApiResponse<StagingLaneManifest>> getByNumber(@PathVariable String stagingNumber) {
        return ResponseEntity.ok(ApiResponse.ok(
                stagingService.getByStagingNumber(stagingNumber), "Staging manifest retrieved"));
    }

    @PostMapping("/manifests/{stagingNumber}/scan-unit")
    public ResponseEntity<ApiResponse<StagingLaneManifest>> scanUnit(
            @PathVariable String stagingNumber,
            @Valid @RequestBody ScanStageUnitRequest request) {
        return ResponseEntity.ok(ApiResponse.ok(
                stagingService.scanUnitIntoStage(stagingNumber, request), "Handling unit scanned into staging lane"));
    }

    @PostMapping("/manifests/{stagingNumber}/palletize")
    public ResponseEntity<ApiResponse<StagingLaneManifest>> consolidatePallet(
            @PathVariable String stagingNumber,
            @Valid @RequestBody ConsolidatePalletInStageRequest request) {
        return ResponseEntity.ok(ApiResponse.ok(
                stagingService.consolidateCartonsOntoPallet(stagingNumber, request),
                "Staged cartons consolidated onto master pallet"));
    }

    @PostMapping("/manifests/{stagingNumber}/cancel")
    public ResponseEntity<ApiResponse<StagingLaneManifest>> cancel(
            @PathVariable String stagingNumber,
            @RequestBody(required = false) Map<String, String> body) {
        String reason = body != null ? body.get("reason") : "Cancelled";
        return ResponseEntity.ok(ApiResponse.ok(
                stagingService.cancelStaging(stagingNumber, reason), "Staging manifest cancelled"));
    }
}