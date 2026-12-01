package com.wms.shipping.load.controller;

import com.wms.common.api.ApiResponse;
import com.wms.shipping.load.dto.AssignStagingToLoadRequest;
import com.wms.shipping.load.dto.AssignVehicleAndDockRequest;
import com.wms.shipping.load.dto.CreateTruckLoadRequest;
import com.wms.shipping.load.model.TruckLoad;
import com.wms.shipping.load.service.TruckLoadService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/api/v1/shipping/loads")
@RequiredArgsConstructor
public class TruckLoadController {

    private final TruckLoadService loadService;

    @PostMapping
    public ResponseEntity<ApiResponse<TruckLoad>> create(@Valid @RequestBody CreateTruckLoadRequest request) {
        return ResponseEntity.ok(ApiResponse.ok(
                loadService.createLoad(request), "Truck load created"));
    }

    @GetMapping
    public ResponseEntity<ApiResponse<List<TruckLoad>>> list(@RequestParam(required = false) String status) {
        return ResponseEntity.ok(ApiResponse.ok(
                loadService.listLoads(status), "Truck loads retrieved"));
    }

    @GetMapping("/{loadNumber}")
    public ResponseEntity<ApiResponse<TruckLoad>> getByNumber(@PathVariable String loadNumber) {
        return ResponseEntity.ok(ApiResponse.ok(
                loadService.getByLoadNumber(loadNumber), "Truck load retrieved"));
    }

    @PostMapping("/{loadNumber}/assign-staging")
    public ResponseEntity<ApiResponse<TruckLoad>> assignStaging(
            @PathVariable String loadNumber,
            @Valid @RequestBody AssignStagingToLoadRequest request) {
        return ResponseEntity.ok(ApiResponse.ok(
                loadService.assignStagingManifestsToLoad(loadNumber, request),
                "Staging manifests assigned to load with capacity & LIFO sequence calculated"));
    }

    @PostMapping("/{loadNumber}/assign-vehicle-dock")
    public ResponseEntity<ApiResponse<TruckLoad>> assignVehicleAndDock(
            @PathVariable String loadNumber,
            @Valid @RequestBody AssignVehicleAndDockRequest request) {
        return ResponseEntity.ok(ApiResponse.ok(
                loadService.assignVehicleAndDock(loadNumber, request),
                "Vehicle and outbound dock door assigned to load"));
    }

    @PostMapping("/{loadNumber}/resequence")
    public ResponseEntity<ApiResponse<TruckLoad>> resequence(
            @PathVariable String loadNumber,
            @RequestBody List<String> orderedHandlingUnitLpns) {
        return ResponseEntity.ok(ApiResponse.ok(
                loadService.resequenceLoadingOrder(loadNumber, orderedHandlingUnitLpns),
                "Truck loading sequence updated"));
    }

    @PostMapping("/{loadNumber}/cancel")
    public ResponseEntity<ApiResponse<TruckLoad>> cancel(
            @PathVariable String loadNumber,
            @RequestBody(required = false) Map<String, String> body) {
        String reason = body != null ? body.get("reason") : "Cancelled";
        return ResponseEntity.ok(ApiResponse.ok(
                loadService.cancelLoad(loadNumber, reason), "Truck load cancelled"));
    }
}