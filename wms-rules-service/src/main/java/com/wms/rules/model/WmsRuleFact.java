package com.wms.rules.model;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class WmsRuleFact {
    // Inputs
    private String tenantId;
    private String skuCode;
    private String storageClass;          // e.g., CHILLED, AMBIENT, HAZMAT, HIGH_VALUE
    private Integer minShelfLifeDays;     // e.g., 30 for Pharma
    private String orderPriority;         // e.g., EXPRESS, STANDARD

    // Outputs populated by Drools rules
    private String recommendedStrategy;   // e.g., FEFO, FIFO, LIFO
    private String targetZone;            // e.g., ZONE_CHILLED_A, ZONE_CAGE_01
    private String matchedRuleName;
}