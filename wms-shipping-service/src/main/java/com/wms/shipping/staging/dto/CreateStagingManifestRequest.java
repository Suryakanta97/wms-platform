package com.wms.shipping.staging.dto;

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
public class CreateStagingManifestRequest {

    private String stagingNumber;

    // BY_DOCK (default) | BY_ROUTE | BY_CUSTOMER | BY_ORDER
    @Builder.Default
    private String stagingMode = "BY_DOCK";

    @NotBlank
    private String stagingLocationCode;        // e.g., STAGE-OUT-DOCK-01

    private String dockDoorCode;               // e.g., DOCK-OUT-01
    private String carrierCode;
    private String routeCode;
    private String customerCode;
    private String customerName;
    private String ownerCustomerCode;

    private List<String> orderNumbers;
    private List<ExpectedUnitInput> expectedUnits;

    private Map<String, Object> customAttributes;

    @Data
    @Builder
    @NoArgsConstructor
    @AllArgsConstructor
    public static class ExpectedUnitInput {
        @NotBlank
        private String handlingUnitLpn;
        @Builder.Default
        private String unitType = "CARTON";    // CARTON | PALLET
        private String orderNumber;
        private String waveNumber;
        private String customerCode;
        private String customerName;
        private String sscc18Barcode;
        private String trackingNumber;
        private String sealNumber;
        private Double grossWeightKg;
    }
}