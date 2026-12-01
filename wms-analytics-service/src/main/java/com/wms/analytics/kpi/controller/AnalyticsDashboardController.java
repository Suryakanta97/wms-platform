package com.wms.analytics.kpi.controller;

import com.wms.analytics.kpi.dto.ExecutiveDashboardDto;
import com.wms.analytics.kpi.dto.SlaScorecardDto;
import com.wms.analytics.kpi.dto.UtilizationMetricsDto;
import com.wms.analytics.kpi.model.KpiAlertRecord;
import com.wms.analytics.kpi.model.OperatorProductivityMetric;
import com.wms.analytics.kpi.model.WarehouseDailyMetrics;
import com.wms.analytics.kpi.service.WarehouseAnalyticsService;
import com.wms.common.api.ApiResponse;
import lombok.RequiredArgsConstructor;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.time.LocalDate;
import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/api/v1/analytics")
@RequiredArgsConstructor
public class AnalyticsDashboardController {

    private final WarehouseAnalyticsService analyticsService;

    @GetMapping("/dashboard/executive")
    public ResponseEntity<ApiResponse<ExecutiveDashboardDto>> executiveDashboard() {
        return ResponseEntity.ok(ApiResponse.ok(
                analyticsService.buildExecutiveDashboard(),
                "Executive warehouse dashboard metrics retrieved"));
    }

    @GetMapping("/utilization")
    public ResponseEntity<ApiResponse<UtilizationMetricsDto>> utilization() {
        return ResponseEntity.ok(ApiResponse.ok(
                analyticsService.getUtilizationReport(),
                "Space, dock, and truck utilization metrics retrieved"));
    }

    @GetMapping("/sla")
    public ResponseEntity<ApiResponse<SlaScorecardDto>> slaScorecard() {
        return ResponseEntity.ok(ApiResponse.ok(
                analyticsService.getSlaScorecard(),
                "Order SLA, quality, and inventory accuracy scorecard retrieved"));
    }

    @GetMapping("/throughput/daily")
    public ResponseEntity<ApiResponse<List<WarehouseDailyMetrics>>> dailyThroughput(
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate fromDate,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate toDate) {
        return ResponseEntity.ok(ApiResponse.ok(
                analyticsService.getDailyThroughputTrend(fromDate, toDate),
                "Daily warehouse throughput trend retrieved"));
    }

    @GetMapping("/productivity/operators")
    public ResponseEntity<ApiResponse<List<OperatorProductivityMetric>>> operatorLeaderboard(
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate date,
            @RequestParam(required = false) String functionalArea) {
        return ResponseEntity.ok(ApiResponse.ok(
                analyticsService.getOperatorLeaderboard(date, functionalArea),
                "Operator productivity leaderboard retrieved"));
    }

    @GetMapping("/alerts")
    public ResponseEntity<ApiResponse<List<KpiAlertRecord>>> listAlerts(
            @RequestParam(required = false) String status) {
        return ResponseEntity.ok(ApiResponse.ok(
                analyticsService.listAlerts(status),
                "Operational KPI alerts retrieved"));
    }

    @PostMapping("/alerts/{alertNumber}/acknowledge")
    public ResponseEntity<ApiResponse<KpiAlertRecord>> acknowledgeAlert(
            @PathVariable String alertNumber,
            @RequestBody(required = false) Map<String, String> body) {
        String operatorId = body != null ? body.getOrDefault("operatorId", "SUPERVISOR") : "SUPERVISOR";
        return ResponseEntity.ok(ApiResponse.ok(
                analyticsService.acknowledgeAlert(alertNumber, operatorId),
                "Operational KPI alert acknowledged"));
    }
}