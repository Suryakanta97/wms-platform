package com.wms.picking.execution.model;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;

@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class PickTaskLine {

    private Integer taskLineNumber;
    private Integer pickSequence;              // Serpentine walk-path sequence from StorageLocation master

    // Source Bin & Stock Coordinates
    private String zoneCode;
    private String locationCode;
    private String lpn;
    private String skuCode;
    private String uom;                        // EACH | CASE | KG | METER | ROLL
    private String lotNumber;

    // Granularity: PIECE | CASE | FULL_PALLET
    private String pickUnitType;

    // Primary Order Reference (for DISCRETE / CLUSTER / PALLET) or "BATCH_CONSOLIDATED"
    private String orderNumber;
    private Integer orderLineNumber;
    private String customerCode;
    private String assignedCartSlot;           // e.g., SLOT-01 for CLUSTER_PICK

    // Order breakdown for BATCH_PICK lines
    @Builder.Default
    private List<PickOrderSplit> orderSplits = new ArrayList<>();

    // Quantities
    private Double targetQty;

    @Builder.Default
    private Double pickedQty = 0.0;

    @Builder.Default
    private Double shortPickedQty = 0.0;

    private String targetToteOrLpn;            // Scanned tote/cart barcode where picked goods are placed
    private String shortPickReason;            // BIN_EMPTY | DAMAGED_STOCK | LOT_MISMATCH | BARCODE_UNREADABLE

    // PENDING -> PICKED | SHORT_PICKED | CANCELLED
    @Builder.Default
    private String lineStatus = "PENDING";

    private Instant pickedAt;
}