package com.wms.analytics.kpi.dto;

import com.wms.analytics.kpi.model.KpiAlertRecord;
import com.wms.analytics.kpi.model.OperatorProductivityMetric;
import com.wms.analytics.kpi.model.WarehouseDailyMetrics;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.time.Instant;
import java.time.LocalDate;
import java.util.List;

@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class ExecutiveDashboardDto {

    private String tenantId;
    private String warehouseId;
    private LocalDate dashboardDate;
    private Instant generatedAt;

    // Live 5-Bucket Inventory Snapshot
    private double totalOnHandUnits;
    private double totalAvailableUnits;
    private double totalReservedUnits;
    private double totalBlockedUnits;
    private double totalInTransitUnits;
    private int activeSkuCount;
    private int activeLpnCount;

    // Live Floor Work-In-Progress Queues
    private int openPutawayTasks;
    private int openReplenishmentTasks;
    private int openPickTasks;
    private int openPackSessions;
    private int openCycleCounts;
    private int openRmas;

    // Today's Cumulative Throughput (from CQRS Event Projector)
    private WarehouseDailyMetrics todayThroughput;

    // Space, Dock & Fleet Utilization
    private UtilizationMetricsDto utilization;

    // SLA, Quality & Inventory Accuracy Scorecard
    private SlaScorecardDto slaScorecard;

    // Top Productive Operators Today
    private List<OperatorProductivityMetric> topOperatorsToday;

    // Unacknowledged Operational Alerts
    private List<KpiAlertRecord> openAlerts;
}