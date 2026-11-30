package com.wms.inventory.stock.dto;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class SkuAvailabilitySummary {
    private String tenantId;
    private String warehouseId;
    private String skuCode;
    private double totalOnHandQty;
    private double totalAvailableQty;
    private double totalReservedQty;
    private double totalBlockedQty;
    private double totalInTransitQty;
    private int activeLocationCount;
    private int activeLpnCount;
}