package com.wms.putaway.replenishment.model;

import com.wms.common.model.TenantAwareDocument;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import lombok.Data;
import lombok.EqualsAndHashCode;
import org.springframework.data.mongodb.core.index.CompoundIndex;
import org.springframework.data.mongodb.core.mapping.Document;

import java.time.Instant;
import java.time.LocalDate;
import java.util.Map;

@Data
@EqualsAndHashCode(callSuper = true)
@Document(collection = "replenishment_tasks")
@CompoundIndex(name = "idx_tenant_wh_rep_task", def = "{'tenantId': 1, 'warehouseId': 1, 'taskNumber': 1}", unique = true)
@CompoundIndex(name = "idx_tenant_wh_rep_dest", def = "{'tenantId': 1, 'warehouseId': 1, 'skuCode': 1, 'destinationPickLocationCode': 1, 'status': 1}")
public class ReplenishmentTask extends TenantAwareDocument {

    @NotBlank
    private String taskNumber;                 // e.g., REP-2026-0001

    @NotBlank
    private String replenishmentType;          // MIN_MAX_THRESHOLD | WAVE_DEMAND | EMERGENCY_SHORT_PICK | MANUAL

    private String triggerReferenceNumber;     // e.g., WAVE-2026-101 or THRESHOLD_SCAN
    private String ownerCustomerCode;          // Sub-customer/brand owner inside a shared 3PL warehouse

    @NotBlank
    private String skuCode;

    private String skuDescription;

    @NotBlank
    private String uom;                        // EACH | CASE | KG | METER | ROLL

    private String allocationStrategy;         // FEFO | FIFO (used to select reserve stock)

    // Source Reserve Location & LPN
    @NotBlank
    private String sourceLocationCode;         // e.g., ZONE_RESERVE_A01-A01-R01-B01

    @NotBlank
    private String sourceLpn;                  // Bulk reserve pallet/roll LPN

    private String lotNumber;
    private LocalDate expiryDate;

    // Destination Forward Pick-Face Location
    @NotBlank
    private String destinationPickLocationCode; // e.g., ZONE_PICK_01-A01-R01-B01

    // Optional target LPN at pick-face (e.g., "LOOSE" when breaking a bulk pallet into a pick bin)
    private String targetLpn;

    @NotNull
    @Positive
    private Double requestedQty;

    private Double replenishedQty;

    // Threshold Audit Snapshot (populated for MIN_MAX_THRESHOLD tasks)
    private Double pickFaceMinThreshold;
    private Double pickFaceMaxThreshold;
    private Double pickFaceQtyAtTrigger;

    private String priority;                   // URGENT | HIGH | NORMAL
    private String assignedOperatorId;

    private Instant assignedAt;
    private Instant startedAt;
    private Instant completedAt;

    // PENDING -> ASSIGNED -> IN_PROGRESS -> COMPLETED | CANCELLED
    private String status;

    private String cancelReason;

    private Map<String, Object> customAttributes;
}