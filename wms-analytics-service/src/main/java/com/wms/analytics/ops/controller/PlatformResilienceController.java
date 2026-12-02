package com.wms.analytics.ops.controller;

import com.wms.analytics.ops.dto.PlatformHealthMatrixDto;
import com.wms.analytics.ops.model.DeadLetterQueueRecord;
import com.wms.analytics.ops.service.PlatformResilienceService;
import com.wms.common.api.ApiResponse;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/api/v1/analytics/ops")
@RequiredArgsConstructor
public class PlatformResilienceController {

    private final PlatformResilienceService resilienceService;

    @GetMapping("/health-matrix")
    public ResponseEntity<ApiResponse<PlatformHealthMatrixDto>> getHealthMatrix() {
        return ResponseEntity.ok(ApiResponse.ok(
                resilienceService.checkPlatformHealthMatrix(),
                "WMS 11-node microservice health & latency matrix retrieved"));
    }

    @GetMapping("/dlq")
    public ResponseEntity<ApiResponse<List<DeadLetterQueueRecord>>> listDlqRecords(
            @RequestParam(required = false) String status) {
        return ResponseEntity.ok(ApiResponse.ok(
                resilienceService.listDlqRecords(status),
                "Kafka Dead-Letter Queue (wms.dlq.errors) records retrieved"));
    }

    @GetMapping("/dlq/{dlqRecordNumber}")
    public ResponseEntity<ApiResponse<DeadLetterQueueRecord>> getDlqRecord(
            @PathVariable String dlqRecordNumber) {
        return ResponseEntity.ok(ApiResponse.ok(
                resilienceService.getByDlqNumber(dlqRecordNumber),
                "DLQ record details retrieved"));
    }

    @PostMapping("/dlq/{dlqRecordNumber}/replay")
    public ResponseEntity<ApiResponse<DeadLetterQueueRecord>> replayDlqRecord(
            @PathVariable String dlqRecordNumber,
            @RequestBody(required = false) Map<String, String> body) {
        String patchedPayload = body != null ? body.get("patchedPayloadJson") : null;
        String overrideTopic = body != null ? body.get("overrideTopic") : null;
        String operatorId = body != null ? body.getOrDefault("operatorId", "PLATFORM_OPS") : "PLATFORM_OPS";
        return ResponseEntity.ok(ApiResponse.ok(
                resilienceService.replayDlqMessage(dlqRecordNumber, patchedPayload, overrideTopic, operatorId),
                "DLQ message replayed onto Kafka topic"));
    }

    @PostMapping("/dlq/{dlqRecordNumber}/discard")
    public ResponseEntity<ApiResponse<DeadLetterQueueRecord>> discardDlqRecord(
            @PathVariable String dlqRecordNumber,
            @RequestBody(required = false) Map<String, String> body) {
        String reason = body != null ? body.get("reason") : "Discarded by operator";
        String operatorId = body != null ? body.getOrDefault("operatorId", "PLATFORM_OPS") : "PLATFORM_OPS";
        return ResponseEntity.ok(ApiResponse.ok(
                resilienceService.discardDlqMessage(dlqRecordNumber, reason, operatorId),
                "DLQ message marked DISCARDED"));
    }
}