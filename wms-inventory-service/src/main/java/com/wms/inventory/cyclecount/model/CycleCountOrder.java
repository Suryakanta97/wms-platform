package com.wms.inventory.cyclecount.model;

import com.wms.common.model.TenantAwareDocument;
import jakarta.validation.constraints.NotBlank;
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
@Document(collection = "cycle_count_orders")
@CompoundIndex(name = "idx_tenant_wh_cc_no", def = "{'tenantId': 1, 'warehouseId': 1, 'countNumber': 1}", unique = true)
@CompoundIndex(name = "idx_tenant_wh_cc_status", def = "{'tenantId': 1, 'warehouseId': 1, 'status': 1}")
public class CycleCountOrder extends TenantAwareDocument {

    @NotBlank
    private String countNumber;                // e.g., CC-2026-0001

    // ABC_SCHEDULED | BIN_AUDIT | SKU_AUDIT | ZERO_STOCK_VERIFICATION | AD_HOC_DISCREPANCY
    @NotBlank
    private String countType;

    private String abcVelocityClass;           // A | B | C (populated for ABC_SCHEDULED counts)
    private String ownerCustomerCode;          // Sub-customer/brand owner inside a shared 3PL warehouse

    // Count Governance Controls
    private boolean blindCount = true;         // Hides system book quantities in RF worksheet DTOs
    private boolean freezeBinsDuringCount = false; // Locks availableQty during active counting
    private Double autoApproveTolerancePct = 0.0;  // Variances within this % auto-approve without supervisor hold
    private Double autoApproveMaxUnits = 0.0;

    private LocalDate scheduledDate;
    private String priority;                   // HIGH | NORMAL | LOW

    // Summary Metrics
    private Integer totalLines = 0;
    private Integer countedLines = 0;
    private Integer discrepancyLineCount = 0;
    private Double totalSystemQty = 0.0;
    private Double totalFinalCountedQty = 0.0;
    private Double netVarianceQty = 0.0;
    private Double inventoryAccuracyPct = 100.0;

    private List<CycleCountLine> lines = new ArrayList<>();

    // Lifecycle & Audit Trail
    private String assignedOperatorId;
    private Instant startedAt;
    private Instant submittedAt;
    private String approvedBySupervisorId;
    private Instant approvedAt;
    private String approvalRemarks;

    // OPEN -> IN_PROGRESS -> PENDING_APPROVAL -> RECOUNT_REQUIRED -> APPROVED_AND_POSTED | CANCELLED
    private String status;

    private String cancelReason;

    private Map<String, Object> customAttributes;
}