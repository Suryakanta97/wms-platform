package com.wms.picking.pickslip.dto;

import jakarta.validation.constraints.NotBlank;
import lombok.Data;

@Data
public class PickNextTaskRequest {

    @NotBlank
    private String pickerOperatorId;

    private String pickerName;
    private String preferredZoneCode;
    private String waveNumber;                 // Optional filter to keep picker on current wave
    private String currentLocationCode;        // Picker's current bin/aisle for shortest-walk routing
    private boolean autoClaimTask = true;      // Locks task as IN_PROGRESS for this picker
    private boolean includePickSlip = true;    // Generates a single-task or active-run PickSlip automatically
}