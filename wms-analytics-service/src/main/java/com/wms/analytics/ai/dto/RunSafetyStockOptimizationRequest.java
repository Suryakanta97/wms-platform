package com.wms.analytics.ai.dto;

import lombok.Data;

@Data
public class RunSafetyStockOptimizationRequest {

    private String skuCode;                    // Optional single SKU filter; null = optimize all forecasted SKUs
    private Double defaultLeadTimeDays = 3.0;
    private Double leadTimeStdDevDays = 0.5;
    private Double classAServiceLevelPct = 99.0;
    private Double classBServiceLevelPct = 95.0;
    private Double classCServiceLevelPct = 90.0;
    private boolean autoApplyToReplenishmentRules = false;
    private String operatorId = "AI_PLANNER";
}