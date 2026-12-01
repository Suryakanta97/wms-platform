package com.wms.picking.execution.model;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class PickOrderSplit {
    private String allocationNumber;
    private String orderNumber;
    private Integer orderLineNumber;
    private String customerCode;
    private Double requiredQty;
    private Double pickedQty;
    private String assignedCartSlot;           // Used in CLUSTER_PICK (e.g., SLOT-01, SLOT-02)
}