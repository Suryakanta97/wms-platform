package com.wms.inventory.kitting.model;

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
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

@Data
@EqualsAndHashCode(callSuper = true)
@Document(collection = "kitting_work_orders")
@CompoundIndex(name = "idx_tenant_wh_kwo_no", def = "{'tenantId': 1, 'warehouseId': 1, 'workOrderNumber': 1}", unique = true)
@CompoundIndex(name = "idx_tenant_wh_kwo_status", def = "{'tenantId': 1, 'warehouseId': 1, 'status': 1}")
public class KittingWorkOrder extends TenantAwareDocument {

    @NotBlank
    private String workOrderNumber;            // e.g., KWO-2026-8F12A09B

    // KIT_ASSEMBLY | DEKIT_DISASSEMBLY
    @NotBlank
    private String workOrderType;

    @NotBlank
    private String bomCode;

    @NotBlank
    private String kitSkuCode;

    private String kitDescription;
    private String kitUom;
    private String ownerCustomerCode;

    // Optional linked outbound Sales Order (for Make-to-Order kitting)
    private String linkedSalesOrderNumber;
    private String priority = "NORMAL";        // URGENT | HIGH | NORMAL

    @NotNull
    @Positive
    private Double plannedKitQuantity;

    private Double completedKitQuantity = 0.0;
    private Double scrapKitQuantity = 0.0;

    // Assembly Station & Output Coordinates
    private String assemblyStationCode = "KIT-STN-01";
    private String targetOutputLocationCode = "STAGE-KIT-01";
    private String outputKitLpn;               // e.g., LPN-KIT-2026-8F12A09B
    private String outputKitLotNumber;         // e.g., KLOT-2026-0001
    private LocalDate outputKitExpiryDate;     // Inherited earliest expiry date among consumed components
    private boolean triggerPutawayTask = true; // Emits PUTAWAY_ELIGIBLE so Module 09 routes finished kits to rack

    // For DEKIT_DISASSEMBLY: source parent kit bin & LPN
    private String sourceKitLocationCode;
    private String sourceKitLpn;
    private String sourceKitLotNumber;

    // Component Allocations (reserved child SKUs for KIT_ASSEMBLY; recovered child SKUs for DEKIT_DISASSEMBLY)
    private List<WorkOrderComponentAllocation> componentAllocations = new ArrayList<>();

    // Costing & Execution Audit Trail
    private Double estimatedLaborCost = 0.0;
    private String currency = "INR";
    private String createdByOperatorId;
    private String assignedOperatorId;
    private Instant startedAt;
    private String completedByOperatorId;
    private Instant completedAt;

    // CREATED -> COMPONENTS_ALLOCATED -> IN_PROGRESS -> COMPLETED | CANCELLED
    private String status;

    private String cancelReason;
    private String remarks;

    private Map<String, Object> customAttributes;
}