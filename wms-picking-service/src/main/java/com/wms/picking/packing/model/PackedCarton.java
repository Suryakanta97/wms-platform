package com.wms.picking.packing.model;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class PackedCarton {

    private Integer cartonSequence;            // 1, 2, 3...
    private Integer totalCartonsInOrder;       // Populated when session completes (Box 1 of N)
    private String cartonLpn;                  // Scanned or pre-assigned Carton LPN (e.g., CTN-2026-8A12F09B)
    private String sscc18Barcode;              // GS1-128 SSCC barcode for EDI 856 / retail compliance

    private String cartonCode;                 // e.g., BOX-GARMENT-MED or ROLL_WRAP_SIOC
    private String containerCategory;          // CORRUGATED_BOX | POLY_MAILER | INSULATED_COLD_BOX | ROLL_WRAP | SIOC
    private boolean shipInOwnContainer;

    // Dimensions in cm
    private Double lengthCm;
    private Double widthCm;
    private Double heightCm;

    // Weight Verification (in kg)
    @Builder.Default
    private Double tareWeightKg = 0.0;

    @Builder.Default
    private Double netItemsWeightKg = 0.0;

    @Builder.Default
    private Double estimatedGrossWeightKg = 0.0;

    private Double actualScaleGrossWeightKg;   // Captured from bench weigh-scale on close
    private Double weightVariancePct;

    // Tamper-Evident Security Seal & Labels
    private String sealNumber;                 // e.g., SEAL-OUT-99412
    private String trackingNumber;             // Populated by Module 19 Label Management
    private boolean labelPrinted;

    // OPEN -> CLOSED_AND_SEALED | REOPENED
    @Builder.Default
    private String status = "OPEN";

    @Builder.Default
    private List<PackedLineDetail> packedItems = new ArrayList<>();

    private String closedByOperatorId;
    private Instant closedAt;

    private Map<String, Object> customAttributes;
}