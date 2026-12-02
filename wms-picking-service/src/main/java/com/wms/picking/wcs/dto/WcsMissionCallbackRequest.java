package com.wms.picking.wcs.dto;

import jakarta.validation.constraints.NotBlank;
import lombok.Data;

@Data
public class WcsMissionCallbackRequest {

    @NotBlank
    private String deviceCode;

    // IN_TRANSIT | ARRIVED_AT_STATION | COMPLETED | ABORTED_FAULT
    @NotBlank
    private String eventStatus;

    private String currentLocationNode;
    private Double coordinateX;
    private Double coordinateY;
    private Integer batteryPct;
    private String faultCode;
    private String faultMessage;
}