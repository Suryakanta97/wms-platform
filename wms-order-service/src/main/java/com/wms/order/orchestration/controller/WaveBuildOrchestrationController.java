package com.wms.order.orchestration.controller;

import com.wms.common.api.ApiResponse;
import com.wms.order.orchestration.dto.CreateScopedWaveRequest;
import com.wms.order.orchestration.dto.UpsertStorerPolicyRequest;
import com.wms.order.orchestration.model.StorerWaveAllocationPolicy;
import com.wms.order.orchestration.model.WaveBuildExecutionRecord;
import com.wms.order.orchestration.service.OrderValidationAndWaveReleaseService;
import com.wms.order.orchestration.service.WaveBuildOrchestrationService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/api/v1/orders/wave-orchestration")
@RequiredArgsConstructor
public class WaveBuildOrchestrationController {

    private final WaveBuildOrchestrationService orchestrationService;
    private final OrderValidationAndWaveReleaseService validationAndReleaseService;

    // --- 1. Storer & Conditional SKU Rule Policies ---

    @PostMapping("/policies")
    public ResponseEntity<ApiResponse<StorerWaveAllocationPolicy>> upsertPolicy(
            @Valid @RequestBody UpsertStorerPolicyRequest request) {
        return ResponseEntity.ok(ApiResponse.ok(
                orchestrationService.savePolicy(request),
                "Storer/SKU wave allocation policy saved"));
    }

    @GetMapping("/policies")
    public ResponseEntity<ApiResponse<List<StorerWaveAllocationPolicy>>> listPolicies() {
        return ResponseEntity.ok(ApiResponse.ok(
                orchestrationService.listPolicies(),
                "Storer/SKU wave allocation policies retrieved"));
    }

    // --- 2. Order Validation, Correct/Resubmit & Ship Closure ---

    @PostMapping("/orders/{orderNumber}/validate")
    public ResponseEntity<ApiResponse<Object>> validateOrder(@PathVariable String orderNumber) {
        return ResponseEntity.ok(ApiResponse.ok(
                (Object) validationAndReleaseService.validateSalesOrder(orderNumber),
                "Sales Order validated"));
    }

    @PutMapping("/orders/{orderNumber}/resubmit")
    public ResponseEntity<ApiResponse<Object>> resubmitOrder(
            @PathVariable String orderNumber,
            @RequestBody(required = false) Map<String, Object> updates) {
        return ResponseEntity.ok(ApiResponse.ok(
                (Object) validationAndReleaseService.resubmitSalesOrder(orderNumber, updates),
                "Sales Order corrected and re-validated"));
    }

    @PostMapping("/orders/mark-shipped")
    public ResponseEntity<ApiResponse<Object>> markOrdersShipped(
            @RequestBody Map<String, Object> body) {
        List<String> orderNos = body.get("orderNumbers") instanceof List<?> list
                ? list.stream().map(String::valueOf).toList()
                : List.of();
        String mbol = body.get("mbolNumber") != null ? String.valueOf(body.get("mbolNumber")) : "";
        String load = body.get("loadNumber") != null ? String.valueOf(body.get("loadNumber")) : "";
        return ResponseEntity.ok(ApiResponse.ok(
                (Object) validationAndReleaseService.markOrdersShippedAndClosed(orderNos, mbol, load),
                "Sales Orders marked SHIPPED and CLOSED"));
    }

    // --- 3. Scoped Wave Build, Allocation, Unallocation & Wave Release ---

    @PostMapping("/waves")
    public ResponseEntity<ApiResponse<WaveBuildExecutionRecord>> createScopedWave(
            @Valid @RequestBody CreateScopedWaveRequest request) {
        return ResponseEntity.ok(ApiResponse.ok(
                orchestrationService.createScopedWave(request),
                "Scoped wave created"));
    }

    @GetMapping("/waves")
    public ResponseEntity<ApiResponse<List<WaveBuildExecutionRecord>>> listWaves() {
        return ResponseEntity.ok(ApiResponse.ok(
                orchestrationService.listWaves(),
                "Wave execution records retrieved"));
    }

    @GetMapping("/waves/{waveNumber}")
    public ResponseEntity<ApiResponse<WaveBuildExecutionRecord>> getWave(
            @PathVariable String waveNumber) {
        return ResponseEntity.ok(ApiResponse.ok(
                orchestrationService.getWave(waveNumber),
                "Wave execution record retrieved"));
    }

    @PostMapping("/waves/{waveNumber}/build")
    public ResponseEntity<ApiResponse<WaveBuildExecutionRecord>> buildWave(
            @PathVariable String waveNumber,
            @RequestBody(required = false) Map<String, String> body) {
        String op = (body != null && body.get("operatorId") != null) ? body.get("operatorId") : "WAVE_PLANNER_01";
        return ResponseEntity.ok(ApiResponse.ok(
                orchestrationService.buildWave(waveNumber, op),
                "Wave build rules evaluated"));
    }

    @PostMapping("/waves/{waveNumber}/allocate")
    public ResponseEntity<ApiResponse<WaveBuildExecutionRecord>> allocateWave(
            @PathVariable String waveNumber,
            @RequestBody(required = false) Map<String, String> body) {
        String op = (body != null && body.get("operatorId") != null) ? body.get("operatorId") : "WAVE_PLANNER_01";
        return ResponseEntity.ok(ApiResponse.ok(
                orchestrationService.allocateWave(waveNumber, op),
                "Wave allocated and released to picking"));
    }

    @PostMapping("/waves/{waveNumber}/unallocate")
    public ResponseEntity<ApiResponse<WaveBuildExecutionRecord>> unallocateWave(
            @PathVariable String waveNumber,
            @RequestBody(required = false) Map<String, String> body) {
        String op = (body != null && body.get("operatorId") != null) ? body.get("operatorId") : "WAVE_PLANNER_01";
        return ResponseEntity.ok(ApiResponse.ok(
                validationAndReleaseService.unallocateWave(waveNumber, op),
                "Wave unallocated and reserved inventory released"));
    }

    @PostMapping("/waves/{waveNumber}/release")
    public ResponseEntity<ApiResponse<WaveBuildExecutionRecord>> releaseWave(
            @PathVariable String waveNumber,
            @RequestBody(required = false) Map<String, String> body) {
        String op = (body != null && body.get("operatorId") != null) ? body.get("operatorId") : "WAVE_PLANNER_01";
        return ResponseEntity.ok(ApiResponse.ok(
                validationAndReleaseService.releaseWave(waveNumber, op),
                "Wave released and Pickslip generated for RDT execution"));
    }
}