package com.wms.analytics.copilot.dto;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class CopilotChatResponse {

    private String sessionId;
    private String reply;
    private String reasoningMode;   // LLM_TOOL_CALLING | DETERMINISTIC_INTENT_ENGINE
    @Builder.Default
    private List<String> toolsInvoked = new ArrayList<>();
    @Builder.Default
    private List<CopilotActionProposal> proposedActions = new ArrayList<>();
    private Map<String, Object> structuredSnapshot;
    private Instant respondedAt;
}