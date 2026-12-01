package com.wms.inventory.stocktake.model;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.time.Instant;

@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class StockTakeTagLine {

    private String tagNumber;                  // e.g., TAG-0001
    private Integer tagSequence;

    // BOOK_SNAPSHOT | FOUND_UNRECORDED
    @Builder.Default
    private String tagSource = "BOOK_SNAPSHOT";

    private String zoneCode;
    private String locationCode;
    private String lpn;
    private String skuCode;
    private String uom;
    private String lotNumber;

    // Frozen Book Quantities at Campaign Freeze Time (0.0 for FOUND_UNRECORDED tags)
    @Builder.Default
    private Double bookOnHandQty = 0.0;

    @Builder.Default
    private Double bookAvailableQty = 0.0;

    @Builder.Default
    private Double bookReservedQty = 0.0;

    @Builder.Default
    private Double bookBlockedQty = 0.0;

    @Builder.Default
    private Double frozenQty = 0.0;

    // Team A (Primary Counter)
    private Double teamACountedQty;
    private String teamAOperatorId;
    private Instant teamACountedAt;

    // Team B (Independent Audit Counter for Double-Blind Verification)
    private Double teamBCountedQty;
    private String teamBOperatorId;
    private Instant teamBCountedAt;

    // Supervisor Recount Pass (used if Team A != Team B or variance exceeds threshold)
    private Double recountQty;
    private String recountedByOperatorId;
    private Instant recountedAt;

    // Final Reconciled Physical Quantity & Financial Variance
    private Double reconciledPhysicalQty;
    private Double varianceQty;                // reconciledPhysicalQty - bookOnHandQty
    private Double unitCost;
    private Double varianceFinancialValue;

    private String discrepancyReasonCode;      // EXACT_MATCH | FOUND_UNRECORDED_STOCK | SHRINKAGE | MISPLACED_BIN | DAMAGED_UNREPORTED
    private String remarks;

    // PENDING -> COUNTED -> TEAM_MISMATCH_RECOUNT -> RECOUNTED -> RECONCILED -> POSTED | WRITTEN_OFF_NO_POST
    @Builder.Default
    private String tagStatus = "PENDING";
}