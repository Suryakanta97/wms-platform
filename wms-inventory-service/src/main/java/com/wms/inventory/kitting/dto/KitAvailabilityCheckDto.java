package com.wms.inventory.kitting.dto;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.util.List;

@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class KitAvailabilityCheckDto {

    private String bomCode;
    private String kitSkuCode;
    private String kitDescription;
    private double requestedKitQuantity;
    private double maxBuildableKits;
    private boolean canFulfillRequestedQuantity;
    private String bottleneckComponentSku;
    private List<ComponentAvailabilityLine> components;

    @Data
    @Builder
    @NoArgsConstructor
    @AllArgsConstructor
    public static class ComponentAvailabilityLine {
        private Integer lineNumber;
        private String componentSkuCode;
        private String componentDescription;
        private String uom;
        private double requiredForRequestedKits;
        private double availableInWarehouse;
        private double shortageQty;
        private double maxKitsSupportedByComponent;
    }
}