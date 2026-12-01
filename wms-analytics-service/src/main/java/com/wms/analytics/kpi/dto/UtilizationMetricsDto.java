package com.wms.analytics.kpi.dto;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class UtilizationMetricsDto {

    // Storage Bin & Space Utilization
    private int totalStorageBins;
    private int occupiedStorageBins;
    private int emptyStorageBins;
    private double binOccupancyPct;

    private double totalWeightCapacityKg;
    private double currentOccupiedWeightKg;
    private double weightSpaceUtilizationPct;

    // Outbound Staging & Dock Door Utilization
    private int activeStagingLanesCount;
    private int unitsAwaitingLoadInStaging;
    private int occupiedOutboundDockDoorsCount;

    // Fleet / Truck Load Utilization
    private int activeTruckLoadsCount;
    private double averageTruckWeightUtilizationPct;
    private double averageTruckVolumeUtilizationPct;
    private double averageTruckPalletUtilizationPct;
}