package com.wms.shipping.load.model;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.time.Instant;

@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class PlannedLoadUnit {

    private Integer loadingSequence;           // 1 = Load into truck first (nose), N = Load last (tail door)
    private Integer stopSequence;              // Delivery drop-off order (N loaded first, 1 loaded last)

    private String handlingUnitLpn;            // Carton LPN (CTN-...) or Master Pallet LPN (PLT-...)
    private String unitType;                   // CARTON | PALLET

    private String orderNumber;
    private String stagingNumber;
    private String stagingLocationCode;
    private String customerCode;
    private String customerName;

    private String sscc18Barcode;
    private String trackingNumber;
    private String sealNumber;

    private Double grossWeightKg;
    private Double volumeCbm;
    private Double palletEquivalent;           // 1.0 for PALLET, 0.25 (or configurable) for loose CARTON

    // PLANNED -> LOADED_ON_TRUCK
    @Builder.Default
    private String loadStatus = "PLANNED";

    private String loadedByOperatorId;
    private Instant loadedAt;
}