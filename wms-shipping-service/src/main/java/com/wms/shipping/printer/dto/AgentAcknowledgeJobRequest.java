package com.wms.shipping.printer.dto;

import jakarta.validation.constraints.NotBlank;
import lombok.Data;

@Data
public class AgentAcknowledgeJobRequest {

    @NotBlank
    private String agentId;

    private boolean success = true;
    private String errorMessage;
}