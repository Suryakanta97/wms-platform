package com.wms.inventory.stock.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import lombok.Data;

@Data
public class StockBlockRequest {

    @NotBlank
    private String locationCode;

    @NotBlank
    private String lpn;

    @NotBlank
    private String skuCode;

    private String lotNumber;

    @NotNull
    @Positive
    private Double quantity;

    // QC_HOLD | DAMAGED_HOLD | BLOCKED | CYCLE_COUNT_FREEZE
    private String holdStatus = "BLOCKED";

    @NotBlank
    private String reasonCode;

    private String operatorId;
}