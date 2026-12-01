package com.wms.shipping.load.dto;

import jakarta.validation.constraints.NotBlank;
import lombok.Data;

@Data
public class AssignVehicleAndDockRequest {

    @NotBlank
    private String vehicleNumber;

    private String vehicleType;
    private String carrierCode;
    private String transporterName;

    @NotBlank
    private String driverName;

    private String driverPhone;
    private String driverLicenseNumber;

    // Outbound loading bay (e.g., DOCK-OUT-01); when provided, transitions load to DOCKED_FOR_LOADING
    private String outboundDockDoorCode;
    private String outboundGateEntryNumber;

    private String operatorId = "DOCK_MASTER";
}