package com.wms.inbound.knitting.dto;

import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import lombok.Data;

import java.util.Map;

@Data
public class RollProductionItem {

    // Optional custom roll barcode; auto-generated if omitted
    private String rollNumber;
    private String rollLpn;

    @NotNull
    @Positive
    private Double netWeightKg;

    private Double grossWeightKg;
    private Double lengthMeters;
    private Double actualGsm;
    private Double widthInches;

    private Map<String, Object> customAttributes;
}