package com.wms.inbound.gate.model;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.util.Map;

@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class SecurityInspection {

    private String expectedSealNumber;
    private String actualSealNumber;
    private boolean sealIntact;

    private boolean driverLicenseVerified;
    private boolean vehicleRegistrationVerified;
    private boolean vehiclePhysicalConditionOk;
    private boolean safetyEquipmentPresent;     // Fire extinguisher, wheel chocks, PPE

    // Optional reefer / cold-chain check at gate for pharma or perishable customers
    private Double recordedTemperatureCelsius;

    private String remarks;

    // Customer-specific security fields (e.g., customsBondNumber, escortVehicleNo, gpsSealId)
    private Map<String, Object> extraChecks;
}