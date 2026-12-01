package com.wms.analytics.labor.model;

import com.wms.common.model.TenantAwareDocument;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import lombok.Data;
import lombok.EqualsAndHashCode;
import org.springframework.data.mongodb.core.index.CompoundIndex;
import org.springframework.data.mongodb.core.mapping.Document;

import java.util.Map;

@Data
@EqualsAndHashCode(callSuper = true)
@Document(collection = "engineered_labor_standards")
@CompoundIndex(
        name = "idx_tenant_wh_std_func_equip",
        def = "{'tenantId': 1, 'warehouseId': 1, 'functionalArea': 1, 'equipmentType': 1}",
        unique = true
)
public class EngineeredLaborStandard extends TenantAwareDocument {

    @NotBlank
    private String standardCode;               // e.g., STD-PICK-RF-01, STD-PUTAWAY-REACH-01

    // RECEIVING | QC_INSPECTION | PUTAWAY | REPLENISHMENT | PICKING | SORTING |
    // PACKING | STAGING | LOADING | RETURNS | INVENTORY_AUDIT
    @NotBlank
    private String functionalArea;

    // MANUAL_CART | RF_HANDHELD | REACH_TRUCK | FORKLIFT | PACK_BENCH | ALL
    private String equipmentType = "ALL";

    private String description;

    // Engineered Throughput Targets
    @NotNull
    @Positive
    private Double targetUnitsPerHour;         // Benchmark UPH at 100% standard pace

    @NotNull
    @Positive
    private Double targetTasksPerHour;         // Benchmark TPH (scans/tasks/cartons per hour)

    // Personal, Fatigue & Delay (PF&D) allowance percentage built into standard (e.g., 12%)
    private Double pfdAllowancePct = 12.0;

    // Labor Costing & Incentive Bonus Structure
    private String currency = "INR";
    private Double baseHourlyWage = 180.0;

    private Double silverThresholdPct = 105.0; // >= 105% efficiency earns Silver bonus
    private Double silverBonusPerHour = 25.0;

    private Double goldThresholdPct = 120.0;   // >= 120% efficiency earns Gold bonus
    private Double goldBonusPerHour = 55.0;

    // Deduction applied to incentive bonus per short-pick, misload, or count error
    private Double errorPenaltyPerIncident = 50.0;

    private boolean active = true;

    private Map<String, Object> customAttributes;
}