package com.wms.inventory.cyclecount.model;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.time.Instant;

@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class CycleCountLine {

    private Integer lineNumber;

    // Bin, Handling Unit & Item Coordinates
    private String locationCode;
    private String lpn;
    private String skuCode;
    private String uom;
    private String lotNumber;
    private String abcVelocityClass;           // A | B | C

    // Book Snapshot captured when the Cycle Count task was generated
    private Double systemBookOnHandQty;
    private Double systemBookAvailableQty;
    private Double systemBookReservedQty;
    private Double systemBookBlockedQty;
    private Double frozenQty;                  // Quantity placed on CYCLE_COUNT_FREEZE if freezeBinsDuringCount=true

    // Pass 1: Initial Physical Count
    private Double firstCountedQty;
    private String firstCountedByOperatorId;
    private Instant firstCountedAt;

    // Pass 2: Supervisor-Triggered Recount (populated if variance exceeded tolerance)
    private Double recountQty;
    private String recountedByOperatorId;
    private Instant recountedAt;

    // Final Effective Count & Discrepancy Metrics
    private Double finalCountedQty;
    private Double varianceQty;                // finalCountedQty - systemBookOnHandQty (+ = gain, - = shrinkage)
    private Double variancePct;
    private Double unitCost;
    private Double varianceFinancialValue;

    private String varianceReasonCode;         // SHRINKAGE | MISPLACED_PUTAWAY | UNRECORDED_RECEIPT | DAMAGE_UNREPORTED | EXACT_MATCH
    private String operatorRemarks;

    // PENDING -> COUNTED -> RECOUNT_REQUIRED -> RECOUNTED -> APPROVED -> REJECTED_NO_ADJUSTMENT
    @Builder.Default
    private String lineStatus = "PENDING";
}