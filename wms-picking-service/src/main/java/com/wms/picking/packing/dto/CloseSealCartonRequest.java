package com.wms.picking.packing.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Positive;
import lombok.Data;

@Data
public class CloseSealCartonRequest {

    @NotBlank
    private String operatorId;

    @NotBlank
    private String cartonLpn;

    // Bench weigh-scale reading in kg
    @Positive
    private Double actualScaleGrossWeightKg;

    // Optional manual seal barcode; auto-generated as SEAL-... if omitted
    private String sealNumber;

    // Customer weight tolerance check (defaults to 5.0% variance allowed before supervisor override)
    private Double maxAllowedWeightVariancePct = 5.0;
    private boolean supervisorWeightOverride = false;
}