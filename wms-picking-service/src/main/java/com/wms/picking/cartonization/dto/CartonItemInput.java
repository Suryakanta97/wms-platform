package com.wms.picking.cartonization.dto;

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
public class CartonItemInput {

    private Integer orderLineNumber;

    @NotBlank
    private String skuCode;

    private String skuDescription;

    @NotBlank
    private String uom;                        // EACH | CASE | KG | METER | ROLL

    private String lotNumber;

    @NotNull
    @Positive
    private Double quantity;

    // Optional dimension/weight overrides (if omitted, resolved from wms-catalog-service)
    private Double lengthCm;
    private Double widthCm;
    private Double heightCm;
    private Double weightKg;

    // True if item ships in its own manufacturer box / roll wrap without repacking into a shipping carton
    private Boolean shipInOwnContainer;
}