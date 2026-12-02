package com.wms.picking.wcs.dto;

import jakarta.validation.constraints.NotBlank;
import lombok.Data;

import java.util.Map;

@Data
public class RegisterWcsDeviceRequest {

    @NotBlank
    private String deviceCode;

    @NotBlank
    private String deviceName;

    // AMR_ROBOT | AGV_TUGGER | PTL_WALL_CONTROLLER | CONVEYOR_DIVERTER | ASRS_SHUTTLE
    @NotBlank
    private String deviceCategory;

    private String vendorName = "GreyOrange";
    private String modelNumber;
    private String firmwareVersion;

    private String zoneCode;
    private String stationCode;
    private String currentLocationNode = "HOME-STAGING-01";
    private Double coordinateX = 0.0;
    private Double coordinateY = 0.0;

    private Double maxPayloadKg = 500.0;
    private Integer batteryPct = 100;
    private Integer lowBatteryThresholdPct = 20;
    private String assignedChargerNode = "CHARGER-BAY-01";

    private String protocolType = "SIMULATED_WCS";
    private String endpointUri;
    private Map<String, Object> customAttributes;
}