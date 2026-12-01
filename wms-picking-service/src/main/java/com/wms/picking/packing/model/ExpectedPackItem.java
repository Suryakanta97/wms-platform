package com.wms.picking.packing.model;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class ExpectedPackItem {

    private Integer orderLineNumber;
    private String skuCode;
    private String skuDescription;
    private String uom;                        // EACH | CASE | KG | METER | ROLL
    private String lotNumber;
    private Double unitWeightKg;

    private Double expectedQty;

    @Builder.Default
    private Double packedQty = 0.0;

    // PENDING -> PARTIALLY_PACKED -> PACKED
    @Builder.Default
    private String itemStatus = "PENDING";

    public double getRemainingToPackQty() {
        double packed = packedQty != null ? packedQty : 0.0;
        return Math.max(0.0, Math.round((expectedQty - packed) * 1000.0) / 1000.0);
    }
}