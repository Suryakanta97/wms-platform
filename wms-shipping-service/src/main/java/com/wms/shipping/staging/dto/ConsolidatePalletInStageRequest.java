package com.wms.shipping.staging.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import lombok.Data;

import java.util.List;

@Data
public class ConsolidatePalletInStageRequest {

    @NotBlank
    private String operatorId;

    // New or pre-printed Master Pallet LPN barcode (PLT-...)
    @NotBlank
    private String masterPalletLpn;

    @NotEmpty
    private List<String> cartonLpnsToConsolidate;

    private Double palletTareWeightKg = 15.0;
}