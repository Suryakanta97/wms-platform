package com.wms.picking.execution.dto;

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
public class PickAllocationInput {

    private String allocationNumber;

    @NotBlank
    private String orderNumber;

    @NotNull
    private Integer lineNumber;

    private String customerCode;

    @NotBlank
    private String skuCode;

    @NotBlank
    private String uom;

    @NotBlank
    private String locationCode;

    @NotBlank
    private String lpn;

    private String lotNumber;

    @NotNull
    @Positive
    private Double allocatedQty;
}