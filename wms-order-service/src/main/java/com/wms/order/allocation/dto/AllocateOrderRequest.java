package com.wms.order.allocation.dto;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class AllocateOrderRequest {

    @Builder.Default
    private String operatorId = "ALLOCATION_ENGINE";

    // Optional override: FEFO | FIFO | LIFO (defaults to SalesOrder override or Drools Rules Engine)
    private String strategyOverride;

    // Optional zone affinity (e.g., "ZONE_PICK" to prioritize forward pick-face bins before bulk reserve)
    private String preferredZonePrefix;
}