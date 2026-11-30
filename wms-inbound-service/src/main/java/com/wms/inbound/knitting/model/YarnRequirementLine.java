package com.wms.inbound.knitting.model;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class YarnRequirementLine {

    @NotBlank
    private String yarnSkuCode;                // e.g., YARN-COT-30S

    private String yarnDescription;

    @NotBlank
    private String uom;                        // KG

    @NotNull
    @Positive
    private Double plannedQtyKg;

    @Builder.Default
    private Double issuedQtyKg = 0.0;

    @Builder.Default
    private Double consumedQtyKg = 0.0;

    private Double blendPercentage;            // e.g., 95.0 for 95% Cotton / 5% Lycra
    private String requiredYarnLot;            // Optional constraint to prevent shade variation
}