package com.wms.putaway.slotting.dto;

import lombok.Data;

import java.util.Map;

@Data
public class RunSlottingOptimizationRequest {

    // FULL_WAREHOUSE (default) | ZONE_TARGETED | FAST_MOVERS_ONLY
    private String optimizationScope = "FULL_WAREHOUSE";

    private String targetZonePrefix;
    private String ownerCustomerCode;
    private Integer maxRecommendations = 25;
    private boolean recalculateAbcBeforeRun = true;
    private String operatorId = "SLOTTING_PLANNER";
    private Map<String, Object> customAttributes;
}