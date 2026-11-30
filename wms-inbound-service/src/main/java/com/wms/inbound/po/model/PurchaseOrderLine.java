package com.wms.inbound.po.model;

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
public class PurchaseOrderLine {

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
    private Double receivedQty = 0.0;

    private Double unitPrice;

    // Customer-specific receiving tolerances (e.g., 5.0 = allow up to +5% over-receipt)
    @Builder.Default
    private Double overDeliveryTolerancePct = 0.0;

    @Builder.Default
    private Double underDeliveryTolerancePct = 0.0;

    @Builder.Default
    private String lineStatus = "OPEN";        // OPEN | PARTIALLY_RECEIVED | FULLY_RECEIVED | CANCELLED

    // Customer-specific attributes (e.g., yarnCount, shade, batch/lot, expectedExpiryDate)
    private Map<String, Object> customAttributes;

    public double getOpenQty() {
        double received = receivedQty != null ? receivedQty : 0.0;
        return Math.max(0.0, orderedQty - received);
    }
}