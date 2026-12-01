package com.wms.shipping.loading.dto;

import jakarta.validation.constraints.NotBlank;
import lombok.Data;

@Data
public class ScanLoadUnitRequest {

    @NotBlank
    private String operatorId;

    // RF scan of the outbound loading dock door barcode (e.g., DOCK-OUT-01)
    @NotBlank
    private String scannedDockDoorCode;

    // RF scan of the truck/trailer barcode or license plate (e.g., KA-01-HG-7890)
    @NotBlank
    private String scannedVehicleNumber;

    // RF scan of the Carton LPN (CTN-...), Master Pallet LPN (PLT-...), or GS1 SSCC-18 barcode
    @NotBlank
    private String scannedHandlingUnitBarcode;

    // Optional supervisor override to bypass LIFO sequence check for awkward/fragile freight
    private boolean bypassSequenceCheck = false;
}