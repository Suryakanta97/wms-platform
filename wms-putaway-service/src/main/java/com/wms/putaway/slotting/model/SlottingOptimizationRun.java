package com.wms.putaway.slotting.model;

import com.wms.common.model.TenantAwareDocument;
import jakarta.validation.constraints.NotBlank;
import lombok.Data;
import lombok.EqualsAndHashCode;
import org.springframework.data.mongodb.core.index.CompoundIndex;
import org.springframework.data.mongodb.core.mapping.Document;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

@Data
@EqualsAndHashCode(callSuper = true)
@Document(collection = "slotting_optimization_runs")
@CompoundIndex(name = "idx_tenant_wh_slot_run_no", def = "{'tenantId': 1, 'warehouseId': 1, 'runNumber': 1}", unique = true)
@CompoundIndex(name = "idx_tenant_wh_slot_status", def = "{'tenantId': 1, 'warehouseId': 1, 'status': 1}")
public class SlottingOptimizationRun extends TenantAwareDocument {

    @NotBlank
    private String runNumber;                  // e.g., SLT-2026-8F12A09B

    // FULL_WAREHOUSE | ZONE_TARGETED | FAST_MOVERS_ONLY
    @NotBlank
    private String optimizationScope;

    private String targetZonePrefix;
    private String ownerCustomerCode;

    // Pre- vs. Post-Optimization Ergonomic & Travel KPIs
    private Integer totalAnalyzedBalances = 0;
    private Integer classASkusAnalyzed = 0;
    private Double preGoldenZoneCompliancePct = 0.0;
    private Double projectedGoldenZoneCompliancePct = 0.0;
    private Double estimatedDailyTravelReductionMeters = 0.0;
    private Double estimatedTravelReductionPct = 0.0;

    private Integer totalRecommendations = 0;
    private Integer executedRecommendationsCount = 0;

    private List<SlottingMoveRecommendation> recommendations = new ArrayList<>();

    private String triggeredByOperatorId;
    private Instant analyzedAt;
    private String approvedBySupervisorId;
    private Instant lastExecutedAt;

    // SIMULATED -> PARTIALLY_EXECUTED -> EXECUTED | CANCELLED
    private String status;

    private Map<String, Object> customAttributes;
}