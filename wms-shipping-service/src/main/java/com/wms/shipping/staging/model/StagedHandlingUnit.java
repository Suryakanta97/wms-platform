package com.wms.shipping.staging.model;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;

@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class StagedHandlingUnit {

    private String handlingUnitLpn;            // Carton LPN (CTN-...) or Master Pallet LPN (PLT-...)
    private String unitType;                   // CARTON | PALLET

    private String orderNumber;
    private String waveNumber;
    private String customerCode;
    private String customerName;

    private String sscc18Barcode;
    private String trackingNumber;
    private String sealNumber;
    private Double grossWeightKg;

    // Populated when unitType = PALLET (lists child Carton LPNs stacked on this pallet)
    @Builder.Default
    private List<String> childCartonLpns = new ArrayList<>();

    // EXPECTED -> STAGED -> ASSIGNED_TO_LOAD
    @Builder.Default
    private String unitStatus = "EXPECTED";

    private String stagedByOperatorId;
    private Instant stagedAt;
}