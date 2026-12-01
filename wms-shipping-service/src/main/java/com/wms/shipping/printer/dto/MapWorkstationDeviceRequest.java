package com.wms.shipping.printer.dto;

import jakarta.validation.constraints.NotBlank;
import lombok.Data;

import java.util.Map;

@Data
public class MapWorkstationDeviceRequest {

    @NotBlank
    private String stationCode;                // e.g., PACK-STN-01

    @NotBlank
    private String labelType;                  // CARTON_LABEL | SHIPPING_LABEL | PALLET_LABEL | ALL

    @NotBlank
    private String primaryPrinterCode;

    private String backupPrinterCode;
    private Integer defaultCopies = 1;
    private Map<String, Object> customAttributes;
}