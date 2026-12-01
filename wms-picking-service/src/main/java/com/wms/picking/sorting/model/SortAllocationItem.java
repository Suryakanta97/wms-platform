package com.wms.picking.sorting.model;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.time.Instant;

@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class SortAllocationItem {

    private Integer itemLineNumber;

    // Sort grouping key: orderNumber (BY_ORDER), destinationCode (BY_DESTINATION), or skuCode|lotNumber (BY_SKU)
    private String sortGroupKey;
    private String assignedChuteCode;          // e.g., PUTWALL-01-CHUTE-01

    // Traceability back to PickTask & SalesOrder
    private String pickTaskNumber;
    private String sourceToteOrLpn;            // Incoming tote barcode from Module 15 Picking
    private String allocationNumber;
    private String orderNumber;
    private Integer orderLineNumber;
    private String customerCode;
    private String destinationCode;            // Route / Store / Staging Dock code

    private String skuCode;
    private String uom;
    private String lotNumber;

    private Double expectedQty;

    @Builder.Default
    private Double sortedQty = 0.0;

    // PENDING -> PARTIALLY_SORTED -> SORTED
    @Builder.Default
    private String itemStatus = "PENDING";

    private Instant lastSortedAt;
}