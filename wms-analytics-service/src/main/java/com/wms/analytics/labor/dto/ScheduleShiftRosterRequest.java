package com.wms.analytics.labor.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import lombok.Data;

import java.time.Instant;
import java.time.LocalDate;
import java.util.Map;

@Data
public class ScheduleShiftRosterRequest {

    private String rosterNumber;               // Auto-generated as RST-<UUID> if omitted

    @NotNull
    private LocalDate shiftDate;

    // MORNING_SHIFT | AFTERNOON_SHIFT | NIGHT_SHIFT | GENERAL_SHIFT
    @NotBlank
    private String shiftCode;

    @NotBlank
    private String operatorId;

    private String operatorName;

    // RECEIVING | PUTAWAY | REPLENISHMENT | PICKING | SORTING | PACKING | STAGING | LOADING | RETURNS | INVENTORY_AUDIT
    @NotBlank
    private String assignedFunctionalArea;

    private String assignedZoneCode;
    private String equipmentType = "ALL";
    private String supervisorId;

    @NotNull
    private Instant scheduledStartAt;

    @NotNull
    private Instant scheduledEndAt;

    private String remarks;
    private Map<String, Object> customAttributes;
}