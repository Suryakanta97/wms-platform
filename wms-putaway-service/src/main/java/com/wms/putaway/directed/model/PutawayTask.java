package com.wms.putaway.directed.model;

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
@Document(collection = "putaway_tasks")
@CompoundIndex(name = "idx_tenant_wh_put_task", def = "{'tenantId': 1, 'warehouseId': 1, 'taskNumber': 1}", unique = true)
@CompoundIndex(name = "idx_tenant_wh_put_lpn", def = "{'tenantId': 1, 'warehouseId': 1, 'lpn': 1, 'status': 1}")
@CompoundIndex(name = "idx_tenant_wh_put_op", def = "{'tenantId': 1, 'warehouseId': 1, 'assignedOperatorId': 1, 'status': 1}")
public class PutawayTask extends TenantAwareDocument {

    @NotBlank
    private String taskNumber;                 // e.g., PUT-2026-0001

    @NotBlank
    private String putawayType;                // INBOUND_RECEIPT | QC_RELEASE | KNITTING_ROLL | CROSS_DOCK

    // Upstream source document traceability
    private String sourceDocumentType;         // GRN | QC_INSPECTION | KNITTING_ORDER
    private String sourceDocumentNumber;
    private String ownerCustomerCode;          // Sub-customer/brand owner inside a shared 3PL warehouse

    @NotBlank
    private String lpn;                        // License Plate Number to move

    @NotBlank
    private String skuCode;

    private String skuDescription;

    @NotBlank
    private String uom;                        // EACH | CASE | KG | METER | ROLL

    @NotNull
    @Positive
    private Double quantity;

    private String lotNumber;
    private LocalDate expiryDate;
    private String storageClass;               // AMBIENT | CHILLED | HAZMAT | HIGH_VALUE | ROLL_RACK
    private String velocityClass;              // A | B | C

    // Source & Directed Destination Bins
    @NotBlank
    private String sourceLocationCode;         // e.g., STAGE-IN-01 or KNIT-OUT-STAGE-01

    private String recommendedZoneCode;        // Populated by Drools Rules Engine
    private String recommendedBinCode;         // System-directed target bin (e.g., Z01-A01-R01-B01)
    private String actualBinCode;              // Scanned destination bin on completion
    private String binOverrideReason;          // Required if actualBinCode != recommendedBinCode

    // Rules Engine Audit Trail
    private String putawayStrategy;            // e.g., DIRECTED_ZONE, FEFO_CONSOLIDATION, ROLL_RACK_SLOTTING
    private String appliedRuleName;

    private String priority;                   // HIGH | NORMAL | LOW
    private String assignedOperatorId;

    private Instant assignedAt;
    private Instant startedAt;
    private Instant completedAt;

    // PENDING -> ASSIGNED -> IN_PROGRESS -> COMPLETED | CANCELLED
    private String status;

    private String cancelReason;

    private Map<String, Object> customAttributes;
}