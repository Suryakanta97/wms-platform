package com.wms.picking.packing.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import lombok.Data;

import java.util.List;

@Data
public class ScanPackItemRequest {

    @NotBlank
    private String operatorId;

    // Target shipping carton LPN barcode (matches pre-assigned CTN-... or opens a new ad-hoc carton)
    @NotBlank
    private String cartonLpn;

    // Required only if cartonLpn was not pre-planned by Cartonization
    private String cartonCode;
    private String containerCategory;
    private Double tareWeightKg;

    // RF barcode scan of the product being packed
    @NotBlank
    private String scannedSkuCode;

    private String scannedLotNumber;
    private List<String> scannedSerialNumbers;
    private String sourceToteLpn;

    @NotNull
    @Positive
    private Double quantity;
}