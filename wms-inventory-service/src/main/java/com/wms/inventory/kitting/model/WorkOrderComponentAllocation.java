package com.wms.inventory.kitting.model;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.time.LocalDate;

@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class WorkOrderComponentAllocation {

    private Integer lineNumber;
    private String componentSkuCode;
    private String componentDescription;
    private String uom;

    // Exact source coordinate reserved in InventoryBalance
    private String sourceLocationCode;
    private String sourceLpn;
    private String lotNumber;
    private LocalDate expiryDate;

    private Double requiredQty;
    private Double allocatedQty;

    @Builder.Default
    private Double consumedQty = 0.0;          // Used in KIT_ASSEMBLY

    @Builder.Default
    private Double recoveredGoodQty = 0.0;     // Used in DEKIT_DISASSEMBLY

    @Builder.Default
    private Double recoveredDamagedQty = 0.0;  // Used in DEKIT_DISASSEMBLY

    // ALLOCATED -> CONSUMED | RECOVERED | RELEASED
    @Builder.Default
    private String allocationStatus = "ALLOCATED";
}