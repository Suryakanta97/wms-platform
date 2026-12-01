package com.wms.shipping.load.dto;

import jakarta.validation.constraints.Positive;
import lombok.Data;

import java.time.Instant;
import java.util.List;
import java.util.Map;

@Data
public class CreateTruckLoadRequest {

    // Optional; auto-generated as LOAD-<UUID> if omitted
    private String loadNumber;

    // FTL (default) | LTL | MILK_RUN | PARCEL_LINEHAUL | INTER_SITE_TRANSFER
    private String loadType = "FTL";

    private String ownerCustomerCode;
    private String carrierCode;
    private String transporterName;
    private String routeCode;
    private String outboundDockDoorCode;

    // Optional immediate truck allocation at load creation
    private String vehicleNumber;
    private String vehicleType = "32FT_MXL";
    private String driverName;
    private String driverPhone;
    private String driverLicenseNumber;

    // Vehicle capacity limits (defaults represent a standard 32ft MXL truck)
    @Positive
    private Double maxWeightCapacityKg = 15000.0;

    @Positive
    private Double maxVolumeCapacityCbm = 45.0;

    @Positive
    private Integer maxPalletCapacity = 20;

    private Instant scheduledDepartureAt;

    // Optional list of STG-... staging manifest numbers from Module 20 to assign immediately
    private List<String> stagingNumbers;

    private String operatorId = "LOAD_PLANNER";
    private Map<String, Object> customAttributes;
}