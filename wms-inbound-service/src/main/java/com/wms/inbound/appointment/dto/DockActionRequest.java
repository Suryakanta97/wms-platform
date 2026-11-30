package com.wms.inbound.appointment.dto;

import lombok.Data;

@Data
public class DockActionRequest {
    private String dockDoorCode;       // Optional override if reassigned at arrival
    private String gateEntryId;
    private String vehicleNumber;
    private String driverName;
    private String driverPhone;
    private String reason;
}