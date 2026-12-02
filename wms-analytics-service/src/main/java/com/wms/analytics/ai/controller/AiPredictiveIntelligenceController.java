package com.wms.analytics.ai.controller;

import com.wms.analytics.ai.dto.IngestDemandHistoryRequest;
import com.wms.analytics.ai.dto.RunDemandForecastRequest;
import com.wms.analytics.ai.dto.RunSafetyStockOptimizationRequest;
import com.wms.analytics.ai.model.DynamicSafetyStockRecommendation;
import com.wms.analytics.ai.model.SkuDailyDemandHistory;
import com.wms.analytics.ai.model.SkuDemandForecast;
import com.wms.analytics.ai.model.WarehouseAnomalyFinding;
import com.wms.analytics.ai.service.AiPredictiveIntelligenceService;
import com.wms.common.api.ApiResponse;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/api/v1/analytics/ai")
@RequiredArgsConstructor
public class AiPredictiveIntelligenceController {

    private final AiPredictiveIntelligenceService aiService;

    // --- Demand Time-Series Ingestion & Forecasting ---
    @PostMapping("/forecasts/ingest-demand")
    public ResponseEntity<ApiResponse<List<SkuDailyDemandHistory>>> ingestDemand(
            @Valid @RequestBody IngestDemandHistoryRequest request) {
        return ResponseEntity.ok(ApiResponse.ok(
                aiService.ingestDemandObservations(request),
                "Historical SKU demand observations ingested"));
    }

    @PostMapping("/forecasts/run")
    public ResponseEntity<ApiResponse<List<SkuDemandForecast>>> runForecasts(
            @RequestBody(required = false) RunDemandForecastRequest request) {
        RunDemandForecastRequest effective = request != null ? request : new RunDemandForecastRequest();
        return ResponseEntity.ok(ApiResponse.ok(
                aiService.generateDemandForecasts(effective),
                "AI Holt Exponential Smoothing demand forecasts & ABC-XYZ segments generated"));
    }

    @GetMapping("/forecasts")
    public ResponseEntity<ApiResponse<List<SkuDemandForecast>>> listForecasts() {
        return ResponseEntity.ok(ApiResponse.ok(
                aiService.listForecasts(), "SKU demand forecasts retrieved"));
    }

    // --- Dynamic Safety Stock, ROP & Pick-Face Threshold Tuning ---
    @PostMapping("/safety-stock/optimize")
    public ResponseEntity<ApiResponse<List<DynamicSafetyStockRecommendation>>> optimizeSafetyStock(
            @RequestBody(required = false) RunSafetyStockOptimizationRequest request) {
        RunSafetyStockOptimizationRequest effective = request != null ? request : new RunSafetyStockOptimizationRequest();
        return ResponseEntity.ok(ApiResponse.ok(
                aiService.computeDynamicSafetyStock(effective),
                "Dynamic safety stock, ROP, and pick-face min/max recommendations generated"));
    }

    @GetMapping("/safety-stock")
    public ResponseEntity<ApiResponse<List<DynamicSafetyStockRecommendation>>> listSafetyStock(
            @RequestParam(required = false) String status) {
        return ResponseEntity.ok(ApiResponse.ok(
                aiService.listSafetyStockRecommendations(status),
                "Dynamic safety stock recommendations retrieved"));
    }

    @PostMapping("/safety-stock/{recommendationNumber}/apply")
    public ResponseEntity<ApiResponse<DynamicSafetyStockRecommendation>> applySafetyStock(
            @PathVariable String recommendationNumber,
            @RequestBody(required = false) Map<String, String> body) {
        String operatorId = body != null ? body.getOrDefault("operatorId", "AI_PLANNER") : "AI_PLANNER";
        return ResponseEntity.ok(ApiResponse.ok(
                aiService.applySafetyStockRecommendation(recommendationNumber, operatorId),
                "AI safety stock thresholds applied to Replenishment Rules"));
    }

    // --- AI Anomaly, Shrinkage & Expiry Risk Detection ---
    @PostMapping("/anomalies/scan")
    public ResponseEntity<ApiResponse<List<WarehouseAnomalyFinding>>> scanAnomalies(
            @RequestParam(defaultValue = "14") int expiryWarningDays,
            @RequestParam(defaultValue = "3.0") double leadTimeDays) {
        return ResponseEntity.ok(ApiResponse.ok(
                aiService.runAnomalyDetectionScan(expiryWarningDays, leadTimeDays),
                "AI warehouse anomaly & risk scan completed"));
    }

    @GetMapping("/anomalies")
    public ResponseEntity<ApiResponse<List<WarehouseAnomalyFinding>>> listAnomalies(
            @RequestParam(required = false) String status) {
        return ResponseEntity.ok(ApiResponse.ok(
                aiService.listAnomalies(status), "AI warehouse anomalies retrieved"));
    }

    @PostMapping("/anomalies/{anomalyNumber}/remediate")
    public ResponseEntity<ApiResponse<WarehouseAnomalyFinding>> remediateAnomaly(
            @PathVariable String anomalyNumber,
            @RequestBody(required = false) Map<String, String> body) {
        String operatorId = body != null ? body.getOrDefault("operatorId", "OP_SUPERVISOR") : "OP_SUPERVISOR";
        return ResponseEntity.ok(ApiResponse.ok(
                aiService.remediateAnomaly(anomalyNumber, operatorId),
                "AI anomaly remediated and follow-up action dispatched"));
    }
}