package com.wms.inventory.cyclecount.dto;

import lombok.Data;

import java.time.LocalDate;
import java.util.List;
import java.util.Map;

@Data
public class CreateCycleCountRequest {

    // Optional; auto-generated as CC-<UUID> if omitted
    private String countNumber;

    // ABC_SCHEDULED | BIN_AUDIT | SKU_AUDIT | ZERO_STOCK_VERIFICATION | AD_HOC_DISCREPANCY
    private String countType = "BIN_AUDIT";

    private String abcVelocityClass;           // A | B | C
    private String ownerCustomerCode;

    // Scope selectors: filter live InventoryBalance records by locationCodes, locationPrefix, and/or skuCodes
    private List<String> locationCodes;
    private String locationPrefix;             // e.g., "ZONE_PICK_01" or "ZONE_ROLL_RACK"
    private List<String> skuCodes;

    // Optional explicit zero-stock line check when verifying an empty bin
    private boolean includeZeroBalanceLocations = false;

    // Governance rules
    private boolean blindCount = true;
    private boolean freezeBinsDuringCount = false;
    private Double autoApproveTolerancePct = 0.0;
    private Double autoApproveMaxUnits = 0.0;

    private LocalDate scheduledDate;
    private String priority = "NORMAL";
    private String assignedOperatorId;

    // Optional unit cost map per SKU for financial variance valuation
    private Map<String, Double> unitCostBySku;
    private Map<String, Object> customAttributes;
}