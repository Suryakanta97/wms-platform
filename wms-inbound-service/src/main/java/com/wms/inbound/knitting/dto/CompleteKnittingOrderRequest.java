package com.wms.inbound.knitting.dto;

import jakarta.validation.constraints.NotBlank;
import lombok.Data;

@Data
public class CompleteKnittingOrderRequest {

    @NotBlank
    private String completedByOperatorId;

    private Double recordedWastageKg;
    private String remarks;
}