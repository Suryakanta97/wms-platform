package com.wms.analytics.copilot.dto;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.util.LinkedHashMap;
import java.util.Map;

@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class CopilotActionProposal {

    private String proposalId;
    private String actionType;      // ALLOCATE_WAVE | RETRY_PRINT_JOB | GENERATE_PICK_SLIP
    private String title;
    private String description;
    private String riskLevel;       // LOW | MEDIUM
    @Builder.Default
    private Map<String, Object> parameters = new LinkedHashMap<>();
}