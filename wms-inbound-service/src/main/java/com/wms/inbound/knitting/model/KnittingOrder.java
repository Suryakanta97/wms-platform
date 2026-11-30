package com.wms.inbound.knitting.model;

import com.wms.common.model.TenantAwareDocument;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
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
@Document(collection = "knitting_orders")
@CompoundIndex(name = "idx_tenant_wh_knit_no", def = "{'tenantId': 1, 'warehouseId': 1, 'knittingOrderNumber': 1}", unique = true)
@CompoundIndex(name = "idx_tenant_wh_knit_status", def = "{'tenantId': 1, 'warehouseId': 1, 'status': 1}")
public class KnittingOrder extends TenantAwareDocument {

    @NotBlank
    private String knittingOrderNumber;        // e.g., KNO-2026-0101

    @NotBlank
    private String executionType;              // IN_HOUSE_MILL | JOB_WORK_SUBCONTRACTOR

    // Optional sub-customer/brand owner inside a shared 3PL warehouse
    private String ownerCustomerCode;

    // Machine or Subcontractor allocation
    private String machineCode;                // e.g., CIRC-KNIT-M04 (for IN_HOUSE_MILL)
    private String subcontractorCode;          // References BusinessPartner (KNITTING_VENDOR)
    private String linkedSalesOrderNumber;     // Optional make-to-order link to Module 12

    // Target Greige Fabric Output Specification
    @NotBlank
    private String fabricSkuCode;              // e.g., FAB-SJ-180GSM-GRG

    private String fabricDescription;
    private String knitStructure;              // SINGLE_JERSEY | RIB_1X1 | INTERLOCK | FLEECE | PIQUE
    private Double targetGsm;
    private Double targetWidthInches;
    private Integer machineGauge;              // e.g., 24, 28
    private Integer machineDiameterInches;     // e.g., 30

    @NotNull
    @Positive
    private Double plannedFabricQtyKg;

    private Double producedFabricQtyKg = 0.0;
    private Integer totalRollsProduced = 0;

    // Process loss / wastage tracking
    private Double allowedWastagePct = 3.0;
    private Double actualWastageKg = 0.0;

    private LocalDate scheduledStartDate;
    private LocalDate dueDate;
    private Instant startedAt;
    private Instant completedAt;

    // CREATED -> YARN_ISSUED -> IN_PRODUCTION -> COMPLETED | CANCELLED
    private String status;

    @Valid
    @NotEmpty
    private List<YarnRequirementLine> yarnRequirements;

    private List<YarnIssueRecord> yarnIssues = new ArrayList<>();
    private List<FabricRoll> generatedRolls = new ArrayList<>();

    private Map<String, Object> customAttributes;
}