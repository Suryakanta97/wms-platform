package com.wms.shipping.yard.dto;

import jakarta.validation.constraints.NotBlank;
import lombok.Data;

@Data
public class GateCheckInRequest {

    @NotBlank
    private String gateOperatorId;

    @NotBlank
    private String vehicleNumber;

    private String trailerNumber;
    private String driverName;
    private String driverPhone;
    private String driverLicenseNumber;
    private String inboundSealNumber;

    // If true and scheduledDockDoorCode is AVAILABLE, routes truck directly to the dock door;
    // otherwise parks the vehicle/trailer in an available YARD_PARKING_SLOT
    private boolean spotDirectlyToDockIfFree = true;
    private String preferredYardLocationCode;
    private String remarks;
}