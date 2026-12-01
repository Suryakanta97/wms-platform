package com.wms.inventory.stocktake.model;

import com.wms.common.model.TenantAwareDocument;
import jakarta.validation.constraints.NotBlank;
import lombok.Data;
import lombok.EqualsAndHashCode;
import org.springframework.data.mongodb.core.index.CompoundIndex;
import org.springframework.data.mongodb.core.mapping.Document;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;

@Data
@EqualsAndHashCode(callSuper = true)
@Document(collection = "stock_take_zone_sheets")
@CompoundIndex(name = "idx_tenant_wh_st_sheet_no", def = "{'tenantId': 1, 'warehouseId': 1, 'sheetNumber': 1}", unique = true)
@CompoundIndex(name = "idx_tenant_wh_st_campaign", def = "{'tenantId': 1, 'warehouseId': 1, 'campaignNumber': 1, 'status': 1}")
public class StockTakeZoneSheet extends TenantAwareDocument {

    @NotBlank
    private String sheetNumber;                // e.g., ST-2026-0001-ZONE_PICK_01

    @NotBlank
    private String campaignNumber;             // Parent StockTakeCampaign

    @NotBlank
    private String zoneCode;

    private String ownerCustomerCode;
    private boolean blindCount = true;
    private boolean doubleBlindRequired = false;

    // Assigned Counting Teams
    private String assignedTeamAOperatorId;
    private String assignedTeamBOperatorId;

    // Sheet-Level Rollup Metrics
    private Integer totalTags = 0;
    private Integer completedTags = 0;
    private Integer discrepancyTags = 0;
    private Double sheetBookQty = 0.0;
    private Double sheetCountedQty = 0.0;
    private Double sheetNetVarianceQty = 0.0;
    private Double sheetFinancialVarianceValue = 0.0;

    private List<StockTakeTagLine> tags = new ArrayList<>();

    private Instant startedAt;
    private Instant submittedAt;

    // OPEN -> COUNTING_IN_PROGRESS -> SUBMITTED -> RECOUNT_REQUIRED -> RECONCILED | CANCELLED
    private String status;
}