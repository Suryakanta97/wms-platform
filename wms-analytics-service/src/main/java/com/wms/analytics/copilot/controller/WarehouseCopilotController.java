package com.wms.analytics.copilot.controller;

import com.wms.analytics.copilot.dto.CopilotChatRequest;
import com.wms.analytics.copilot.dto.CopilotChatResponse;
import com.wms.analytics.copilot.dto.CopilotExecuteActionRequest;
import com.wms.analytics.copilot.service.WarehouseCopilotAgentService;
import com.wms.analytics.copilot.service.WarehouseCopilotToolsService;
import com.wms.common.api.ApiResponse;
import com.wms.common.tenant.TenantContext;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.util.Map;

@RestController
@RequestMapping("/api/v1/copilot")
@RequiredArgsConstructor
public class WarehouseCopilotController {

    private final WarehouseCopilotAgentService copilotAgentService;
    private final WarehouseCopilotToolsService toolsService;

    @PostMapping("/chat")
    public ResponseEntity<ApiResponse<CopilotChatResponse>> chat(
            @Valid @RequestBody CopilotChatRequest request) {
        return ResponseEntity.ok(ApiResponse.ok(
                copilotAgentService.chat(request),
                "Copilot response generated"));
    }

    @PostMapping("/actions/execute")
    public ResponseEntity<ApiResponse> executeApprovedAction(
            @Valid @RequestBody CopilotExecuteActionRequest request) {
        String tenantId = TenantContext.getTenantId();
        String warehouseId = TenantContext.getWarehouseId();
        if (warehouseId == null || warehouseId.isBlank()) {
            throw new IllegalArgumentException("X-Warehouse-Id header is required");
        }
        Map<String, Object> result = toolsService.executeApprovedAction(
                tenantId,
                warehouseId,
                request.getActionType(),
                request.getApprovedByOperatorId(),
                request.getParameters()
        );
        return ResponseEntity.ok(ApiResponse.ok(result, "Approved Copilot action executed"));
    }
}