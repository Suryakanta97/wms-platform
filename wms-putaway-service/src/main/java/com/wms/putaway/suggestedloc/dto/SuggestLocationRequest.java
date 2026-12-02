package com.wms.putaway.suggestedloc.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import lombok.Data;

import java.util.List;

@Data
public class SuggestLocationRequest {

    @NotBlank
    private String skuCode;

    private String skuDescription;

    // AMBIENT | COLD_CHAIN | HAZMAT | FRAGILE | BULK | TEXTILE_ROLL | HIGH_VALUE
    @NotBlank
    private String itemType = "AMBIENT";

    // SMALL_BIN | MEDIUM_TOTE | LARGE_CARTON | PALLET_LOAD
    private String packageSizeClass = "MEDIUM_TOTE";

    @NotNull
    @Positive
    private Double quantity;

    private String uom = "EACH";

    // Physical dimensions per unit (used to verify bin volume & weight fit)
    private Double unitWeightKg = 1.0;
    private Double unitVolumeCbm = 0.01;
    private Double lengthCm;
    private Double widthCm;
    private Double heightCm;

    private String lotNumber;
    private String preferredZoneCode;
    private boolean preferSameSkuConsolidation = true;
    private boolean requireEmptyBin = false;
    private List<String> excludeLocationCodes;
    private Integer maxCandidates = 5;
}