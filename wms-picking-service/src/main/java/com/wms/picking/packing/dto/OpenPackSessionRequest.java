package com.wms.picking.packing.dto;

import jakarta.validation.constraints.NotBlank;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.util.List;
import java.util.Map;

@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class OpenPackSessionRequest {

    private String sessionNumber;

    @NotBlank
    private String orderNumber;

    private String waveNumber;
    private String sortSessionNumber;
    private String customerCode;
    private String ownerCustomerCode;

    @Builder.Default
    private String packStationCode = "PACK-STN-01";

    @Builder.Default
    private String stagingDockCode = "STAGE-OUT-01";

    private String carrierCode;

    @Builder.Default
    private String priority = "NORMAL";

    private String operatorId;

    // Optional explicit items; if omitted, auto-populated from active CartonizationPlan or Wave PickTasks
    private List<PackItemInput> items;

    private Map<String, Object> customAttributes;

    @Data
    @Builder
    @NoArgsConstructor
    @AllArgsConstructor
    public static class PackItemInput {
        private Integer orderLineNumber;
        private String skuCode;
        private String skuDescription;
        private String uom;
        private String lotNumber;
        private Double unitWeightKg;
        private Double expectedQty;
    }
}