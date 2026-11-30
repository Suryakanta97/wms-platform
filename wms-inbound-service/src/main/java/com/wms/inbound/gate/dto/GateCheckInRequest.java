package com.wms.inbound.gate.dto;

import com.wms.inbound.gate.model.SecurityInspection;
import jakarta.validation.constraints.NotBlank;
import lombok.Data;

import java.util.List;
import java.util.Map;

@Data
public class GateCheckInRequest {

    @NotBlank
    private String gateEntryNumber;

    @NotBlank
    private String gateCode;

    private String movementDirection = "INBOUND";
    private String ownerCustomerCode;

    @NotBlank
    private String vehicleNumber;

    private String vehicleType;
    private String carrierCode;
    private String transporterName;

    @NotBlank
    private String driverName;

    @NotBlank
    private String driverLicenseNumber;

    private String driverPhone;
    private String helperName;

    private String appointmentNumber;
    private List<String> asnNumbers;
    private List<String> poNumbers;

    private SecurityInspection securityInspection;
    private Double grossWeightKg;

    @NotBlank
    private String securityGuardId;

    // Customer-specific policy flag: if true and sealIntact == false, reject vehicle at gate
    private boolean rejectOnBrokenSeal = true;

    private Map<String, Object> customAttributes;
}