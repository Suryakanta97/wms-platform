package com.wms.order.orchestration.model;

import com.wms.common.model.TenantAwareDocument;
import jakarta.validation.constraints.NotBlank;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.EqualsAndHashCode;
import lombok.NoArgsConstructor;
import org.springframework.data.mongodb.core.index.CompoundIndex;
import org.springframework.data.mongodb.core.mapping.Document;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

@Data
@EqualsAndHashCode(callSuper = true)
@Document(collection = "wave_build_execution_records")
@CompoundIndex(name = "idx_tenant_wh_wv_exec_no", def = "{'tenantId': 1, 'warehouseId': 1, 'waveNumber': 1}", unique = true)
public class WaveBuildExecutionRecord extends TenantAwareDocument {

    @NotBlank
    private String waveNumber;                 // e.g., WV-2026-8F12A09B

    // Wave Filter Dimensions: SKU + Storer + Location + Warehouse (Facility)
    @NotBlank
    private String ownerCustomerCode;          // Storer

    private String filterSkuCode;              // Specific SKU or "*"
    private String filterLocationCode;         // Specific Location / Zone or "*"

    private String appliedPolicyScope;         // STORER_DEFAULT | STORER_SKU_OVERRIDE
    private String allocationMode;             // AUTOMATED | MANUAL
    private String allocationStrategy;         // FEFO | FIFO | STRICT_LOTTABLE

    private List<String> includedOrderNumbers = new ArrayList<>();
    private Double totalRequestedWaveUnits = 0.0;
    private Double eligibleInventoryUnitsFound = 0.0;
    private Double totalAllocatedUnits = 0.0;

    // Audit trail of rules executed during Wave Build
    private List<RuleCheckResult> waveBuildRuleResults = new ArrayList<>();

    // Allocated stock lines (exact bin, LPN, lot, and lottable01..15)
    private List<AllocatedWaveLine> allocatedLines = new ArrayList<>();

    private Instant createdAt;
    private Instant builtAt;
    private Instant allocatedAt;
    private String allocatedByOperatorId;

    // CREATED -> BUILD_FAILED -> BUILT_AWAITING_ALLOCATION -> ALLOCATED_AND_RELEASED_TO_PICKING
    private String status;

    @Data
    @Builder
    @NoArgsConstructor
    @AllArgsConstructor
    public static class RuleCheckResult {
        private String ruleCode;               // SKU_USABILITY_RULE | INVENTORY_PRESENCE_RULE | LOTTABLE_15_COMPLIANCE_RULE
        private String ruleDescription;
        private boolean passed;
        private String details;
    }

    @Data
    @Builder
    @NoArgsConstructor
    @AllArgsConstructor
    public static class AllocatedWaveLine {
        private String orderNumber;
        private String skuCode;
        private String locationCode;
        private String lpn;
        private String lotNumber;
        private Map<String, Object> lottables;
        private Double allocatedQty;
        private String pickTaskNumber;
    }
}