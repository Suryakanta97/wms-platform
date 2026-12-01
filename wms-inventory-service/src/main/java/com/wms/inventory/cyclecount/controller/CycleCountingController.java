package com.wms.inventory.cyclecount.controller;

import com.wms.common.api.ApiResponse;
import com.wms.inventory.cyclecount.dto.ApproveOrRecountRequest;
import com.wms.inventory.cyclecount.dto.CounterWorksheetView;
import com.wms.inventory.cyclecount.dto.CreateCycleCountRequest;
import com.wms.inventory.cyclecount.dto.SubmitCycleCountRequest;
import com.wms.inventory.cyclecount.model.CycleCountOrder;
import com.wms.inventory.cyclecount.service.CycleCountingService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/api/v1/inventory/cycle-counts")
@RequiredArgsConstructor
public class CycleCountingController {

    private final CycleCountingService cycleCountingService;

    @PostMapping
    public ResponseEntity<ApiResponse<CycleCountOrder>> create(@RequestBody CreateCycleCountRequest request) {
        return ResponseEntity.ok(ApiResponse.ok(
                cycleCountingService.createCycleCount(request), "Cycle count order created"));
    }

    @GetMapping
    public ResponseEntity<ApiResponse<List<CycleCountOrder>>> list(
            @RequestParam(required = false) String status,
            @RequestParam(required = false) String operatorId) {
        return ResponseEntity.ok(ApiResponse.ok(
                cycleCountingService.listCycleCounts(status, operatorId), "Cycle count orders retrieved"));
    }

    @GetMapping("/{countNumber}")
    public ResponseEntity<ApiResponse<CycleCountOrder>> getByNumber(@PathVariable String countNumber) {
        return ResponseEntity.ok(ApiResponse.ok(
                cycleCountingService.getByCountNumber(countNumber), "Cycle count order retrieved"));
    }

    @GetMapping("/{countNumber}/worksheet")
    public ResponseEntity<ApiResponse<CounterWorksheetView>> worksheet(@PathVariable String countNumber) {
        return ResponseEntity.ok(ApiResponse.ok(
                cycleCountingService.getCounterWorksheet(countNumber), "RF cycle count worksheet retrieved"));
    }

    @PostMapping("/{countNumber}/submit")
    public ResponseEntity<ApiResponse<CycleCountOrder>> submitCounts(
            @PathVariable String countNumber,
            @Valid @RequestBody SubmitCycleCountRequest request) {
        return ResponseEntity.ok(ApiResponse.ok(
                cycleCountingService.submitCounts(countNumber, request), "Cycle count quantities submitted"));
    }

    @PostMapping("/{countNumber}/review")
    public ResponseEntity<ApiResponse<CycleCountOrder>> reviewAndApprove(
            @PathVariable String countNumber,
            @Valid @RequestBody ApproveOrRecountRequest request) {
        return ResponseEntity.ok(ApiResponse.ok(
                cycleCountingService.reviewAndApprove(countNumber, request), "Cycle count review processed"));
    }

    @PostMapping("/{countNumber}/cancel")
    public ResponseEntity<ApiResponse<CycleCountOrder>> cancel(
            @PathVariable String countNumber,
            @RequestBody(required = false) Map<String, String> body) {
        String reason = body != null ? body.get("reason") : "Cancelled";
        return ResponseEntity.ok(ApiResponse.ok(
                cycleCountingService.cancelCycleCount(countNumber, reason), "Cycle count cancelled"));
    }
}