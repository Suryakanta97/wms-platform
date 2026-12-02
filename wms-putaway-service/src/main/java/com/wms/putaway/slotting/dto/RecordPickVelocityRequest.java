package com.wms.putaway.slotting.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Positive;
import lombok.Data;

import java.util.List;

@Data
public class RecordPickVelocityRequest {

    @NotBlank
    private String skuCode;

    private String skuDescription;
    private String ownerCustomerCode;

    @Positive
    private long pickHits = 1L;

    @Positive
    private double unitsPicked = 1.0;

    private List<String> coPickedSkuCodes;
}