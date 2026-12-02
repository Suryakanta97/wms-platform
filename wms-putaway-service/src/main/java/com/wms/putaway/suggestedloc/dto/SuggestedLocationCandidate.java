package com.wms.putaway.suggestedloc.dto;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class SuggestedLocationCandidate {

    private Integer rank;
    private String locationCode;
    private String zoneCode;
    private String aisleCode;
    private String rackCode;
    private Integer levelNumber;
    private String locationType;               // PICK_FACE | STORAGE_BIN | BULK_FLOOR
    private String ergonomicTier;              // GOLDEN_ZONE | LOWER_REACH | HIGH_BAY | BULK_FLOOR

    private Double matchScore;                 // 0.0 to 100.0
    private Double remainingWeightCapacityKg;
    private Double remainingVolumeCapacityCbm;
    private Double projectedWeightUtilizationPct;
    private Double projectedVolumeUtilizationPct;

    private boolean hasExistingSameSkuStock;
    private String selectionReason;
}