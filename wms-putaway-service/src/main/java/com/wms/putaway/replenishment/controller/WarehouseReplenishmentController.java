package com.wms.putaway.replenishment.controller;

import com.wms.common.api.ApiResponse;
import com.wms.putaway.replenishment.dto.CompleteReplenishmentRequest;
import com.wms.putaway.replenishment.dto.CreateReplenishmentRequest;
import com.wms.putaway.replenishment.dto.ThresholdReplenishmentRequest;
import com.wms.putaway.replenishment.model.ReplenishmentTask;
import com.wms.putaway.replenishment.service.WarehouseReplenishmentService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/api/v1/putaway/replenishment")
@RequiredArgsConstructor
public class WarehouseReplenishmentController {

    private final WarehouseReplenishmentService replenishmentService;

    @PostMapping("/evaluate-threshold")
    public ResponseEntity<ApiResponse<List<ReplenishmentTask>>> evaluateThreshold(
            @Valid @RequestBody ThresholdReplenishmentRequest request) {
        List<ReplenishmentTask> tasks = replenishmentService.triggerMinMaxReplenishment(request);
        String msg = tasks.isEmpty()
                ? "Pick-face inventory is above minimum threshold; no replenishment needed"
                : "Generated " + tasks.size() + " replenishment task(s) from reserve storage";
        return ResponseEntity.ok(ApiResponse.ok(tasks, msg));
    }

    @PostMapping("/tasks")
    public ResponseEntity<ApiResponse<ReplenishmentTask>> createTask(
            @Valid @RequestBody CreateReplenishmentRequest request) {
        return ResponseEntity.ok(ApiResponse.ok(
                replenishmentService.createReplenishmentTask(request), "Replenishment task created"));
    }

    @GetMapping("/tasks")
    public ResponseEntity<ApiResponse<List<ReplenishmentTask>>> list(@RequestParam(required = false) String status) {
        return ResponseEntity.ok(ApiResponse.ok(
                replenishmentService.listTasks(status), "Replenishment tasks retrieved"));
    }

    @GetMapping("/tasks/operator/{operatorId}")
    public ResponseEntity<ApiResponse<List<ReplenishmentTask>>> operatorQueue(@PathVariable String operatorId) {
        return ResponseEntity.ok(ApiResponse.ok(
                replenishmentService.listOperatorQueue(operatorId), "Operator replenishment queue retrieved"));
    }

    @GetMapping("/tasks/{taskNumber}")
    public ResponseEntity<ApiResponse<ReplenishmentTask>> getByNumber(@PathVariable String taskNumber) {
        return ResponseEntity.ok(ApiResponse.ok(
                replenishmentService.getByTaskNumber(taskNumber), "Replenishment task retrieved"));
    }

    @PostMapping("/tasks/{taskNumber}/assign")
    public ResponseEntity<ApiResponse<ReplenishmentTask>> assign(
            @PathVariable String taskNumber,
            @RequestBody Map<String, String> body) {
        String operatorId = body.getOrDefault("operatorId", "OP_REPLENISH");
        return ResponseEntity.ok(ApiResponse.ok(
                replenishmentService.assignTask(taskNumber, operatorId), "Replenishment task assigned"));
    }

    @PostMapping("/tasks/{taskNumber}/start")
    public ResponseEntity<ApiResponse<ReplenishmentTask>> start(
            @PathVariable String taskNumber,
            @RequestBody Map<String, String> body) {
        String operatorId = body.getOrDefault("operatorId", "OP_REPLENISH");
        return ResponseEntity.ok(ApiResponse.ok(
                replenishmentService.startTask(taskNumber, operatorId), "Replenishment task started"));
    }

    @PostMapping("/tasks/{taskNumber}/complete")
    public ResponseEntity<ApiResponse<ReplenishmentTask>> complete(
            @PathVariable String taskNumber,
            @Valid @RequestBody CompleteReplenishmentRequest request) {
        return ResponseEntity.ok(ApiResponse.ok(
                replenishmentService.completeReplenishment(taskNumber, request),
                "Replenishment completed and pick-face stock movement queued"));
    }

    @PostMapping("/tasks/{taskNumber}/cancel")
    public ResponseEntity<ApiResponse<ReplenishmentTask>> cancel(
            @PathVariable String taskNumber,
            @RequestBody(required = false) Map<String, String> body) {
        String reason = body != null ? body.get("reason") : "Cancelled";
        return ResponseEntity.ok(ApiResponse.ok(
                replenishmentService.cancelTask(taskNumber, reason), "Replenishment task cancelled"));
    }
}