package com.wms.shipping.loading.model;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.time.Instant;

@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class LoadedUnitScanRecord {

    private Integer loadingSequence;           // 1 = Load into nose of truck first, N = Load last at tail door
    private Integer stopSequence;              // Multi-stop drop-off sequence

    private String handlingUnitLpn;            // Carton LPN (CTN-...) or Pallet LPN (PLT-...)
    private String unitType;                   // CARTON | PALLET
    private String sscc18Barcode;              // Alternate GS1-128 barcode accepted by RF scanner
    private String trackingNumber;

    private String orderNumber;
    private String stagingNumber;
    private String stagingLocationCode;
    private String customerCode;
    private Double grossWeightKg;

    // PENDING -> VERIFIED_LOADED | SHORT_LOADED
    @Builder.Default
    private String verificationStatus = "PENDING";

    private String scannedBarcodeValue;
    private String verifiedByOperatorId;
    private Instant verifiedAt;
}