package com.wms.putaway.slotting.controller;

import com.wms.common.api.ApiResponse;
import com.wms.putaway.slotting.dto.ExecuteSlottingMovesRequest;
import com.wms.putaway.slotting.dto.RecordPickVelocityRequest;
import com.wms.putaway.slotting.dto.RunSlottingOptimizationRequest;
import com.wms.putaway.slotting.model.SkuVelocityProfile;
import com.wms.putaway.slotting.model.SlottingOptimizationRun;
import com.wms.putaway.slotting.service.SlottingOptimizationService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.util.List;

@RestController
@RequestMapping("/api/v1/putaway/slotting")
@RequiredArgsConstructor
public class SlottingOptimizationController {

    private final SlottingOptimizationService slottingService;

    // --- SKU Velocity & Pareto ABC Endpoints ---
    @PostMapping("/velocity/record")
    public ResponseEntity<ApiResponse<SkuVelocityProfile>> recordVelocity(
            @Valid @RequestBody RecordPickVelocityRequest request) {
        return ResponseEntity.ok(ApiResponse.ok(
                slottingService.recordPickActivity(request), "SKU pick velocity telemetry recorded"));
    }

    @PostMapping("/velocity/recalculate")
    public ResponseEntity<ApiResponse<List<SkuVelocityProfile>>> recalculateAbc() {
        return ResponseEntity.ok(ApiResponse.ok(
                slottingService.recalculateParetoAbcClassifications(),
                "Pareto ABC velocity classifications recalculated"));
    }

    @GetMapping("/velocity")
    public ResponseEntity<ApiResponse<List<SkuVelocityProfile>>> listVelocity(
            @RequestParam(required = false) String abcClass) {
        return ResponseEntity.ok(ApiResponse.ok(
                slottingService.listVelocityProfiles(abcClass), "SKU velocity profiles retrieved"));
    }

    // --- Slotting Optimization Runs & Execution ---
    @PostMapping("/runs")
    public ResponseEntity<ApiResponse<SlottingOptimizationRun>> runOptimization(
            @RequestBody(required = false) RunSlottingOptimizationRequest request) {
        RunSlottingOptimizationRequest effective = request != null ? request : new RunSlottingOptimizationRequest();
        return ResponseEntity.ok(ApiResponse.ok(
                slottingService.runSlottingOptimization(effective),
                "Slotting optimization analysis completed"));
    }

    @GetMapping("/runs")
    public ResponseEntity<ApiResponse<List<SlottingOptimizationRun>>> listRuns(
            @RequestParam(required = false) String status) {
        return ResponseEntity.ok(ApiResponse.ok(
                slottingService.listRuns(status), "Slotting optimization runs retrieved"));
    }

    @GetMapping("/runs/{runNumber}")
    public ResponseEntity<ApiResponse<SlottingOptimizationRun>> getRun(@PathVariable String runNumber) {
        return ResponseEntity.ok(ApiResponse.ok(
                slottingService.getRunByNumber(runNumber), "Slotting optimization run retrieved"));
    }

    @PostMapping("/runs/{runNumber}/execute")
    public ResponseEntity<ApiResponse<SlottingOptimizationRun>> executeMoves(
            @PathVariable String runNumber,
            @Valid @RequestBody ExecuteSlottingMovesRequest request) {
        return ResponseEntity.ok(ApiResponse.ok(
                slottingService.executeApprovedRecommendations(runNumber, request),
                "Approved slotting moves executed via Stock Transfers"));
    }
}