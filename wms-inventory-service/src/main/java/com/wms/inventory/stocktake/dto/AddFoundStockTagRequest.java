package com.wms.inventory.stocktake.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import lombok.Data;

@Data
public class AddFoundStockTagRequest {

    @NotBlank
    private String operatorId;

    @NotBlank
    private String locationCode;

    @NotBlank
    private String lpn;

    @NotBlank
    private String skuCode;

    private String uom = "EACH";
    private String lotNumber = "NONE";

    @NotNull
    @Positive
    private Double countedQty;

    private Double unitCost = 0.0;
    private String remarks;
}