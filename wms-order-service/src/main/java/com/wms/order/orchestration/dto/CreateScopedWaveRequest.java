package com.wms.order.orchestration.dto;

import jakarta.validation.constraints.NotBlank;
import lombok.Data;

import java.util.List;

@Data
public class CreateScopedWaveRequest {

    private String waveNumber;                 // Auto-generated as WV-<UUID> if omitted

    @NotBlank
    private String ownerCustomerCode;          // Storer (mandatory)

    private String skuCode = "*";              // Specific SKU or "*"
    private String locationCode = "*";         // Specific Location / Zone prefix or "*"
    private List<String> orderNumbers;         // Optional explicit order list; if omitted, pulls open Storer orders

    private boolean autoBuildImmediately = true;
    private String operatorId = "WAVE_PLANNER_01";
}