package com.wms.analytics.copilot.dto;

import jakarta.validation.constraints.NotBlank;
import lombok.Data;

import java.util.LinkedHashMap;
import java.util.Map;

@Data
public class CopilotExecuteActionRequest {

    @NotBlank
    private String actionType;

    private String approvedByOperatorId = "SUP_TOWER_01";
    private Map<String, Object> parameters = new LinkedHashMap<>();
}