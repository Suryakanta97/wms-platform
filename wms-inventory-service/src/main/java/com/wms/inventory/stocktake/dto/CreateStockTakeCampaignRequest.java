package com.wms.inventory.stocktake.dto;

import jakarta.validation.constraints.NotBlank;
import lombok.Data;

import java.time.LocalDate;
import java.util.List;
import java.util.Map;

@Data
public class CreateStockTakeCampaignRequest {

    // Optional; auto-generated as ST-<UUID> if omitted
    private String campaignNumber;

    @NotBlank
    private String campaignName;

    // WALL_TO_WALL (default) | MULTI_ZONE | CLIENT_WALL_TO_WALL
    private String campaignScope = "WALL_TO_WALL";

    private String ownerCustomerCode;

    // Optional zone filter for MULTI_ZONE campaigns (if omitted, snapshots all active zones in warehouse)
    private List<String> zoneCodes;

    private boolean freezeInventoryDuringCampaign = true;
    private boolean blindCount = true;
    private boolean doubleBlindTeamCount = false;
    private boolean allowFoundStockTags = true;

    private LocalDate scheduledDate;
    private String currency = "INR";
    private String initiatedByOperatorId = "INV_CONTROLLER";

    // Optional team assignment per zoneCode (e.g., {"ZONE_PICK_01": "TEAM_A_01"})
    private Map<String, String> teamAByZone;
    private Map<String, String> teamBByZone;

    // Optional unit cost map per SKU for financial variance reporting
    private Map<String, Double> unitCostBySku;
    private Map<String, Object> customAttributes;
}