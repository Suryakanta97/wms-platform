package com.wms.picking.execution.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.PositiveOrZero;
import lombok.Data;

@Data
public class ConfirmPickLineRequest {

    @NotBlank
    private String operatorId;

    @NotNull
    private Integer taskLineNumber;

    // RF handheld barcode scan checks
    @NotBlank
    private String scannedLocationCode;

    @NotBlank
    private String scannedLpn;

    @NotBlank
    private String scannedSkuCode;

    @NotNull
    @PositiveOrZero
    private Double pickedQty;

    // Tote/cart LPN barcode where the operator places picked items
    private String targetToteOrLpn;

    // Required when pickedQty < targetQty
    private String shortPickReason;
}