package com.wms.picking.pickslip.model;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class PickSlipLine {

    private Integer walkSequence;              // 1, 2, 3... sorted in serpentine aisle order
    private String pickTaskNumber;
    private String orderNumber;

    // Exact Warehouse Picking Coordinates
    private String zoneCode;
    private String aisleCode;
    private String locationCode;               // e.g., Z-PICK-A01-B2
    private String sourceLpn;                  // Exact pallet/tote barcode to scan
    private String lotNumber;
    private String expiryDate;

    // Item & Quantity Instructions
    private String skuCode;
    private String skuDescription;
    private Double quantityToPick;
    private String uom;

    private String taskStatus;                 // OPEN | IN_PROGRESS | COMPLETED
}