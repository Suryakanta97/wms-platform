package com.wms.putaway.directed.controller;

import com.wms.common.api.ApiResponse;
import com.wms.putaway.directed.dto.AssignPutawayRequest;
import com.wms.putaway.directed.dto.CompletePutawayRequest;
import com.wms.putaway.directed.dto.CreatePutawayTaskRequest;
import com.wms.putaway.directed.model.PutawayTask;
import com.wms.putaway.directed.service.DirectedPutawayService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/api/v1/putaway/tasks")
@RequiredArgsConstructor
public class DirectedPutawayController {

    private final DirectedPutawayService putawayService;

    @PostMapping
    public ResponseEntity<ApiResponse<PutawayTask>> create(@Valid @RequestBody CreatePutawayTaskRequest request) {
        return ResponseEntity.ok(ApiResponse.ok(
                putawayService.createDirectedTask(request), "Directed putaway task created"));
    }

    @GetMapping
    public ResponseEntity<ApiResponse<List<PutawayTask>>> list(@RequestParam(required = false) String status) {
        return ResponseEntity.ok(ApiResponse.ok(
                putawayService.listTasks(status), "Putaway tasks retrieved"));
    }

    @GetMapping("/operator/{operatorId}")
    public ResponseEntity<ApiResponse<List<PutawayTask>>> operatorQueue(@PathVariable String operatorId) {
        return ResponseEntity.ok(ApiResponse.ok(
                putawayService.listOperatorQueue(operatorId), "Operator putaway queue retrieved"));
    }

    @GetMapping("/{taskNumber}")
    public ResponseEntity<ApiResponse<PutawayTask>> getByNumber(@PathVariable String taskNumber) {
        return ResponseEntity.ok(ApiResponse.ok(
                putawayService.getByTaskNumber(taskNumber), "Putaway task retrieved"));
    }

    @PostMapping("/{taskNumber}/assign")
    public ResponseEntity<ApiResponse<PutawayTask>> assign(
            @PathVariable String taskNumber,
            @Valid @RequestBody AssignPutawayRequest request) {
        return ResponseEntity.ok(ApiResponse.ok(
                putawayService.assignTask(taskNumber, request), "Putaway task assigned"));
    }

    @PostMapping("/{taskNumber}/start")
    public ResponseEntity<ApiResponse<PutawayTask>> start(
            @PathVariable String taskNumber,
            @RequestBody Map<String, String> body) {
        String operatorId = body.getOrDefault("operatorId", "OP_PUTAWAY");
        return ResponseEntity.ok(ApiResponse.ok(
                putawayService.startTask(taskNumber, operatorId), "Putaway task started"));
    }

    @PostMapping("/{taskNumber}/complete")
    public ResponseEntity<ApiResponse<PutawayTask>> complete(
            @PathVariable String taskNumber,
            @Valid @RequestBody CompletePutawayRequest request) {
        return ResponseEntity.ok(ApiResponse.ok(
                putawayService.completePutaway(taskNumber, request), "Putaway completed and inventory movement queued"));
    }

    @PostMapping("/{taskNumber}/cancel")
    public ResponseEntity<ApiResponse<PutawayTask>> cancel(
            @PathVariable String taskNumber,
            @RequestBody(required = false) Map<String, String> body) {
        String reason = body != null ? body.get("reason") : "Cancelled";
        return ResponseEntity.ok(ApiResponse.ok(
                putawayService.cancelTask(taskNumber, reason), "Putaway task cancelled"));
    }
}