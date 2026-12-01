package com.wms.order.wave.model;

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
@Document(collection = "pick_waves")
@CompoundIndex(name = "idx_tenant_wh_wave_no", def = "{'tenantId': 1, 'warehouseId': 1, 'waveNumber': 1}", unique = true)
@CompoundIndex(name = "idx_tenant_wh_wave_status", def = "{'tenantId': 1, 'warehouseId': 1, 'status': 1}")
public class PickWave extends TenantAwareDocument {

    @NotBlank
    private String waveNumber;                 // e.g., WAVE-2026-0001

    // Controls how Module 15 (Picking) generates tasks:
    // DISCRETE_ORDER | BATCH_PICK | ZONE_PICK | CLUSTER_PICK | FULL_PALLET
    @NotBlank
    private String waveType;

    // Optional sub-customer/brand owner inside a shared 3PL warehouse
    private String ownerCustomerCode;

    // Wave Grouping / Routing Criteria
    private String carrierCode;
    private String routeCode;
    private String priority;                   // SAME_DAY | URGENT | HIGH | NORMAL
    private String stagingDockCode;            // e.g., STAGE-OUT-DOCK-01

    // Consolidated Orders & Summary Metrics
    private List<String> orderNumbers = new ArrayList<>();
    private Integer totalOrderCount = 0;
    private Integer totalLineCount = 0;
    private Double totalAllocatedUnits = 0.0;
    private Integer totalPickTaskCount = 0;

    // Lifecycle & Timestamps
    private String plannedByOperatorId;
    private String releasedByOperatorId;
    private Instant releasedAt;
    private Instant completedAt;

    // PLANNED -> RELEASED -> PICKING_IN_PROGRESS -> COMPLETED | CANCELLED
    private String status;

    private String cancelReason;

    // Customer-specific wave attributes (e.g., maxCartSlots, cutOffWindow, autoPrintLabels)
    private Map<String, Object> customAttributes;
}