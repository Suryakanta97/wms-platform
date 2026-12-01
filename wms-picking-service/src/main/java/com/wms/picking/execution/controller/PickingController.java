package com.wms.picking.execution.controller;

import com.wms.common.api.ApiResponse;
import com.wms.picking.execution.dto.ConfirmPickLineRequest;
import com.wms.picking.execution.dto.GeneratePickTasksRequest;
import com.wms.picking.execution.model.PickTask;
import com.wms.picking.execution.service.PickingExecutionService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/api/v1/picking/tasks")
@RequiredArgsConstructor
public class PickingController {

    private final PickingExecutionService pickingService;

    @PostMapping("/generate")
    public ResponseEntity<ApiResponse<List<PickTask>>> generate(@Valid @RequestBody GeneratePickTasksRequest request) {
        return ResponseEntity.ok(ApiResponse.ok(
                pickingService.generatePickTasks(request), "Directed pick tasks generated"));
    }

    @GetMapping
    public ResponseEntity<ApiResponse<List<PickTask>>> list(
            @RequestParam(required = false) String status,
            @RequestParam(required = false) String waveNumber) {
        return ResponseEntity.ok(ApiResponse.ok(
                pickingService.listTasks(status, waveNumber), "Pick tasks retrieved"));
    }

    @GetMapping("/operator/{operatorId}")
    public ResponseEntity<ApiResponse<List<PickTask>>> operatorQueue(@PathVariable String operatorId) {
        return ResponseEntity.ok(ApiResponse.ok(
                pickingService.listOperatorQueue(operatorId), "Operator pick queue retrieved"));
    }

    @GetMapping("/{pickTaskNumber}")
    public ResponseEntity<ApiResponse<PickTask>> getByNumber(@PathVariable String pickTaskNumber) {
        return ResponseEntity.ok(ApiResponse.ok(
                pickingService.getByPickTaskNumber(pickTaskNumber), "Pick task retrieved"));
    }

    @PostMapping("/{pickTaskNumber}/assign")
    public ResponseEntity<ApiResponse<PickTask>> assign(
            @PathVariable String pickTaskNumber,
            @RequestBody Map<String, String> body) {
        String operatorId = body.getOrDefault("operatorId", "OP_PICK_01");
        String cartId = body.get("cartOrEquipmentId");
        return ResponseEntity.ok(ApiResponse.ok(
                pickingService.assignTask(pickTaskNumber, operatorId, cartId), "Pick task assigned"));
    }

    @PostMapping("/{pickTaskNumber}/start")
    public ResponseEntity<ApiResponse<PickTask>> start(
            @PathVariable String pickTaskNumber,
            @RequestBody Map<String, String> body) {
        String operatorId = body.getOrDefault("operatorId", "OP_PICK_01");
        return ResponseEntity.ok(ApiResponse.ok(
                pickingService.startTask(pickTaskNumber, operatorId), "Pick task started"));
    }

    @PostMapping("/{pickTaskNumber}/confirm-line")
    public ResponseEntity<ApiResponse<PickTask>> confirmLine(
            @PathVariable String pickTaskNumber,
            @Valid @RequestBody ConfirmPickLineRequest request) {
        return ResponseEntity.ok(ApiResponse.ok(
                pickingService.confirmPickLine(pickTaskNumber, request), "Pick line confirmed"));
    }

    @PostMapping("/{pickTaskNumber}/cancel")
    public ResponseEntity<ApiResponse<PickTask>> cancel(
            @PathVariable String pickTaskNumber,
            @RequestBody(required = false) Map<String, String> body) {
        String reason = body != null ? body.get("reason") : "Cancelled";
        return ResponseEntity.ok(ApiResponse.ok(
                pickingService.cancelTask(pickTaskNumber, reason), "Pick task cancelled"));
    }
}