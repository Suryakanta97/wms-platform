package com.wms.putaway.slotting.model;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.time.Instant;

@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class SlottingMoveRecommendation {

    private Integer sequenceNumber;
    private String recommendationId;           // e.g., SLM-001

    // FAST_MOVER_TO_GOLDEN_ZONE | EVICT_SLOW_MOVER_FROM_GOLDEN | FRAGMENTED_BIN_CONSOLIDATION
    private String optimizationRule;

    private String skuCode;
    private String skuDescription;
    private String abcVelocityClass;           // A | B | C
    private String uom;
    private String lpn;
    private String lotNumber;
    private Double moveQuantity;

    // Current Sub-Optimal Coordinate
    private String fromLocationCode;
    private String fromErgonomicTier;

    // Recommended Optimal Coordinate
    private String toLocationCode;
    private String toErgonomicTier;

    // Impact & Priority Scoring (0 - 100)
    private Double priorityScore;
    private Double estimatedTravelSavingsMetersPerDay;
    private String rationale;

    // Execution Tracking (linked to Module 27 StockTransferOrder upon approval)
    private String transferOrderNumber;
    private Instant executedAt;
    private String executionError;

    // RECOMMENDED -> EXECUTED | SKIPPED | FAILED
    @Builder.Default
    private String status = "RECOMMENDED";
}