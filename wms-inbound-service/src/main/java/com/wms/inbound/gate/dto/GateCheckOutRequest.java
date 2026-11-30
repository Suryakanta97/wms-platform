package com.wms.inbound.gate.dto;

import jakarta.validation.constraints.NotBlank;
import lombok.Data;

@Data
public class GateCheckOutRequest {

    @NotBlank
    private String securityGuardId;

    private Double tareWeightKg;
    private boolean emptyVehicleVerified = true;
    private String remarks;
}