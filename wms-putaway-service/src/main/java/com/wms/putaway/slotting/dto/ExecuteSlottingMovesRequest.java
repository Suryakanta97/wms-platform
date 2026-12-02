package com.wms.putaway.slotting.dto;

import jakarta.validation.constraints.NotBlank;
import lombok.Data;

import java.util.List;

@Data
public class ExecuteSlottingMovesRequest {

    @NotBlank
    private String supervisorId;

    // Optional subset of recommendationIds (e.g., ["SLM-001"]); if omitted, executes all RECOMMENDED moves
    private List<String> recommendationIds;
}