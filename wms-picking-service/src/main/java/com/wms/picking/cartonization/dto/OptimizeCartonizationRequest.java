package com.wms.picking.cartonization.dto;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.util.List;
import java.util.Map;

@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class OptimizeCartonizationRequest {

    @NotBlank
    private String orderNumber;

    private String waveNumber;
    private String sortSessionNumber;
    private String customerCode;
    private String ownerCustomerCode;

    // Optional restriction to specific carton codes (e.g., ["BOX-SMALL", "BOX-MED"] or ["INSULATED-COLD-01"])
    private List<String> allowedCartonCodes;

    // Optional override: if true, avoids splitting an order across multiple cartons when a single large carton fits
    @Builder.Default
    private boolean preferSingleCarton = true;

    @Builder.Default
    private String operatorId = "CARTONIZATION_ENGINE";

    @Valid
    @NotEmpty
    private List<CartonItemInput> items;

    private Map<String, Object> customAttributes;
}