package com.wms.picking.wcs.dto;

import jakarta.validation.constraints.NotBlank;
import lombok.Data;

@Data
public class ConveyorDivertRequest {

    @NotBlank
    private String diverterDeviceCode;

    private String scannerStationNode = "SCN-LOOP-MAIN-01";

    @NotBlank
    private String scannedBarcode;

    private Double measuredWeightKg;
    private Double maxAllowedWeightKg = 35.0;
}