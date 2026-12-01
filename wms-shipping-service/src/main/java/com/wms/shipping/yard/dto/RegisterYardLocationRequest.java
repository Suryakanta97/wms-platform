package com.wms.shipping.yard.dto;

import jakarta.validation.constraints.NotBlank;
import lombok.Data;

import java.util.Map;

@Data
public class RegisterYardLocationRequest {

    @NotBlank
    private String yardLocationCode;           // e.g., DOCK-OUT-01, DOCK-IN-01, YARD-SLOT-01

    @NotBlank
    private String locationName;

    // DOCK_DOOR | YARD_PARKING_SLOT
    @NotBlank
    private String locationCategory;

    // INBOUND | OUTBOUND | DUAL
    private String dockDirection = "DUAL";
    private boolean reeferPowerAvailable = false;
    private Double maxVehicleLengthFeet = 53.0;
    private Map<String, Object> customAttributes;
}