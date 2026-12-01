package com.wms.picking.cartonization.model;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.util.ArrayList;
import java.util.List;

@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class PlannedCarton {

    private Integer cartonSequence;            // 1, 2, 3... (Box 1 of N)
    private String preAssignedCartonLpn;       // Pre-generated LPN barcode (e.g., CTN-2026-8A12F09B)
    private String cartonCode;                 // Selected CartonType code or "SIOC_ORIGINAL"
    private String containerCategory;          // CORRUGATED_BOX | ROLL_WRAP | SIOC
    private boolean shipInOwnContainer;

    private Double innerLengthCm;
    private Double innerWidthCm;
    private Double innerHeightCm;

    private Double tareWeightKg;
    private Double netItemsWeightKg;
    private Double estimatedGrossWeightKg;     // tareWeightKg + netItemsWeightKg

    private Double usedVolumeCcm;
    private Double usableVolumeCcm;
    private Double volumeUtilizationPct;
    private Double weightUtilizationPct;

    @Builder.Default
    private List<CartonItemAssignment> items = new ArrayList<>();
}