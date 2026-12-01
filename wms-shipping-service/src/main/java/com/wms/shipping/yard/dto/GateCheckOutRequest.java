package com.wms.shipping.yard.dto;

import jakarta.validation.constraints.NotBlank;
import lombok.Data;

@Data
public class GateCheckOutRequest {

    @NotBlank
    private String gateOperatorId;

    private String outboundSealNumber;
    private String remarks;
}