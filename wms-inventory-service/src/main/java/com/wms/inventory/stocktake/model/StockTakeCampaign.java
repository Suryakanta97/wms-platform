package com.wms.inventory.stocktake.model;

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
@Document(collection = "stock_take_campaigns")
@CompoundIndex(name = "idx_tenant_wh_st_camp_no", def = "{'tenantId': 1, 'warehouseId': 1, 'campaignNumber': 1}", unique = true)
@CompoundIndex(name = "idx_tenant_wh_st_camp_status", def = "{'tenantId': 1, 'warehouseId': 1, 'status': 1}")
public class StockTakeCampaign extends TenantAwareDocument {

    @NotBlank
    private String campaignNumber;             // e.g., ST-2026-0001

    @NotBlank
    private String campaignName;               // e.g., Q4 2026 Wall-to-Wall Physical Inventory

    // WALL_TO_WALL | MULTI_ZONE | CLIENT_WALL_TO_WALL
    @NotBlank
    private String campaignScope;

    private String ownerCustomerCode;          // Sub-customer/brand owner inside a shared 3PL warehouse
    private List<String> includedZoneCodes = new ArrayList<>();
    private List<String> sheetNumbers = new ArrayList<>();

    // Governance & Audit Controls
    private boolean freezeInventoryDuringCampaign = true;
    private boolean blindCount = true;
    private boolean doubleBlindTeamCount = false; // Requires both Team A & Team B counts to match
    private boolean allowFoundStockTags = true;

    private LocalDate scheduledDate;
    private String currency = "INR";

    // Warehouse-Wide Campaign KPIs
    private Integer totalZoneSheets = 0;
    private Integer completedZoneSheets = 0;
    private Integer totalTagsCount = 0;
    private Integer discrepancyTagsCount = 0;
    private Integer foundUnrecordedTagsCount = 0;

    private Double totalBookUnits = 0.0;
    private Double totalPhysicalCountedUnits = 0.0;
    private Double totalGainUnits = 0.0;
    private Double totalShrinkageUnits = 0.0;
    private Double netVarianceUnits = 0.0;
    private Double netVarianceFinancialValue = 0.0;
    private Double overallInventoryAccuracyPct = 100.0;

    // Executive Sign-Off & Lifecycle Timestamps
    private String initiatedByOperatorId;
    private Instant frozenAt;
    private Instant reconciledAt;
    private String approvedByControllerId;
    private Instant postedAt;
    private String signOffRemarks;

    // DRAFT -> FROZEN_IN_PROGRESS -> PENDING_RECONCILIATION -> RECONCILED -> POSTED_TO_LEDGER | CANCELLED
    private String status;

    private String cancelReason;

    private Map<String, Object> customAttributes;
}