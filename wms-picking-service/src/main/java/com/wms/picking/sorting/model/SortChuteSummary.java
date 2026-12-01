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
public class SortChuteSummary {

    private String chuteCode;                  // e.g., PUTWALL-01-CHUTE-01
    private String sortGroupKey;               // Order / Destination / SKU key assigned to this chute

    private String orderNumber;
    private String customerCode;
    private String destinationCode;
    private String skuCode;

    // Outbound pack tote / carton LPN placed inside the cubby to carry sorted goods to Packing
    private String outboundPackToteLpn;

    @Builder.Default
    private Double totalExpectedQty = 0.0;

    @Builder.Default
    private Double totalSortedQty = 0.0;

    // OPEN -> SORTING -> READY_FOR_PACKING -> RELEASED_TO_PACK
    @Builder.Default
    private String chuteStatus = "OPEN";

    private Instant completedAt;
}