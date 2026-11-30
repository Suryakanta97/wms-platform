package com.wms.putaway.replenishment.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Positive;
import lombok.Data;

@Data
public class CompleteReplenishmentRequest {

    @NotBlank
    private String operatorId;

    @NotBlank
    private String scannedSourceLocationCode;

    @NotBlank
    private String scannedSourceLpn;

    @NotBlank
    private String scannedDestinationLocationCode;

    // Optional: defaults to requestedQty if full requested quantity was moved
    @Positive
    private Double confirmedQty;

    private String targetLpn;
}