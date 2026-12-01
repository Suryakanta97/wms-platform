package com.wms.shipping.staging.dto;

import jakarta.validation.constraints.NotBlank;
import lombok.Data;

@Data
public class ScanStageUnitRequest {

    @NotBlank
    private String operatorId;

    // RF barcode scan of the physical staging lane sign/floor barcode
    @NotBlank
    private String scannedStagingLocationCode;

    // RF barcode scan of the Carton LPN (CTN-...) or Pallet LPN (PLT-...)
    @NotBlank
    private String scannedHandlingUnitLpn;

    // Optional override if scanning a newly consolidated pallet LPN not pre-listed
    private String unitType;
    private String orderNumber;
    private Double grossWeightKg;
}