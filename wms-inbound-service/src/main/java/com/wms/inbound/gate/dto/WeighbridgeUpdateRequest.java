package com.wms.inbound.gate.dto;

import lombok.Data;

@Data
public class WeighbridgeUpdateRequest {
    private Double grossWeightKg;
    private Double tareWeightKg;
}