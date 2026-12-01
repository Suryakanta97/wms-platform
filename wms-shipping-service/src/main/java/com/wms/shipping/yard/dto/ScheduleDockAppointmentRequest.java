package com.wms.shipping.yard.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import lombok.Data;

import java.time.Instant;
import java.util.Map;

@Data
public class ScheduleDockAppointmentRequest {

    private String appointmentNumber;          // Auto-generated as APT-<UUID> if omitted

    // INBOUND_RECEIVING | OUTBOUND_LOADING | LIVE_UNLOAD | DROP_TRAILER | RETURN_RMA
    @NotBlank
    private String appointmentType;

    private String ownerCustomerCode;
    private String asnNumber;
    private String rmaNumber;
    private String loadNumber;
    private String shipmentNumber;

    @NotBlank
    private String carrierCode;

    private String transporterName;
    private String vehicleNumber;
    private String trailerNumber;
    private String vehicleType = "32FT_MXL";
    private String driverName;
    private String driverPhone;
    private String driverLicenseNumber;

    private String scheduledDockDoorCode;

    @NotNull
    private Instant scheduledStartAt;

    @NotNull
    private Instant scheduledEndAt;

    private Integer gracePeriodMinutes = 30;
    private Integer freeDwellMinutes = 120;
    private String remarks;
    private Map<String, Object> customAttributes;
}