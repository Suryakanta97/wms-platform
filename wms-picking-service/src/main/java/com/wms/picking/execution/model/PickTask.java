package com.wms.picking.execution.model;

import com.wms.common.model.TenantAwareDocument;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import lombok.Data;
import lombok.EqualsAndHashCode;
import org.springframework.data.mongodb.core.index.CompoundIndex;
import org.springframework.data.mongodb.core.mapping.Document;

import java.time.Instant;
import java.util.List;
import java.util.Map;

@Data
@EqualsAndHashCode(callSuper = true)
@Document(collection = "pick_tasks")
@CompoundIndex(name = "idx_tenant_wh_pick_no", def = "{'tenantId': 1, 'warehouseId': 1, 'pickTaskNumber': 1}", unique = true)
@CompoundIndex(name = "idx_tenant_wh_pick_wave", def = "{'tenantId': 1, 'warehouseId': 1, 'waveNumber': 1, 'status': 1}")
@CompoundIndex(name = "idx_tenant_wh_pick_op", def = "{'tenantId': 1, 'warehouseId': 1, 'assignedOperatorId': 1, 'status': 1}")
public class PickTask extends TenantAwareDocument {

    @NotBlank
    private String pickTaskNumber;             // e.g., PCK-2026-8F12A09B

    // PIECE_PICK | CASE_PICK | PALLET_PICK | BATCH_PICK | ZONE_PICK | CLUSTER_PICK
    @NotBlank
    private String pickMode;

    private String waveNumber;
    private String orderNumber;                // Populated for single-order discrete/pallet tasks
    private String ownerCustomerCode;          // Sub-customer/brand owner inside a shared 3PL warehouse

    private String zoneCode;                   // Populated when pickMode = ZONE_PICK
    private String cartOrEquipmentId;          // Pick cart / pallet jack / reach truck ID
    private String stagingOrPackLocationCode;  // e.g., STAGE-OUT-DOCK-01 or PACK-STATION-01

    private String priority;                   // SAME_DAY | URGENT | HIGH | NORMAL

    // True for BATCH_PICK / multi-order ZONE_PICK that must pass through Module 16 (Sorting) before Packing
    private boolean requiresSorting;

    private String assignedOperatorId;
    private Instant assignedAt;
    private Instant startedAt;
    private Instant completedAt;

    // PENDING -> ASSIGNED -> IN_PROGRESS -> COMPLETED | SHORT_PICKED | CANCELLED
    private String status;

    private String cancelReason;

    @NotEmpty
    private List<PickTaskLine> lines;

    private Map<String, Object> customAttributes;
}