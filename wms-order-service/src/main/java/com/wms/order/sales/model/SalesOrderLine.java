package com.wms.order.sales.model;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.util.Map;

@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class SalesOrderLine {

    @NotNull
    private Integer lineNumber;

    @NotBlank
    private String skuCode;

    private String skuDescription;

    @NotBlank
    private String uom;                        // EACH | CASE | KG | METER | ROLL

    @NotNull
    @Positive
    private Double orderedQty;

    @Builder.Default
    private Double allocatedQty = 0.0;

    @Builder.Default
    private Double pickedQty = 0.0;

    @Builder.Default
    private Double packedQty = 0.0;

    @Builder.Default
    private Double shippedQty = 0.0;

    @Builder.Default
    private Double backorderedQty = 0.0;

    private Double unitPrice;

    // Customer-specific allocation constraints (used by Module 13 Allocation)
    private String requestedLotNumber;         // e.g., pin a specific dye-lot for textile orders
    private Integer minRemainingShelfLifeDays; // e.g., 90 days minimum shelf life for pharma/retail

    // OPEN | PARTIALLY_ALLOCATED | ALLOCATED | BACKORDERED | PICKING | PACKED | SHIPPED | CANCELLED
    @Builder.Default
    private String lineStatus = "OPEN";

    // Customer-specific attributes (e.g., giftWrap, vasLabelRequired, shadeCode, hsCode)
    private Map<String, Object> customAttributes;

    public double getUnallocatedQty() {
        double allocated = allocatedQty != null ? allocatedQty : 0.0;
        return Math.max(0.0, orderedQty - allocated);
    }
}