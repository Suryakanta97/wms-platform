package com.wms.inbound.qc.model;

import jakarta.validation.constraints.NotBlank;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class QcCheckParameter {

    @NotBlank
    private String parameterName;              // e.g., YARN_COUNT, GSM, TENSILE_STRENGTH, STORAGE_TEMP_C, COA_VERIFIED

    private String expectedSpec;               // e.g., "30s +/- 0.5", "2C to 8C", "PASS"
    private Double minThreshold;
    private Double maxThreshold;
    private String actualValue;                // Recorded measurement by QC inspector
    private boolean passed;
    private String remarks;
}