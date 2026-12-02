package com.wms.analytics.ai.service;

import com.wms.analytics.ai.client.AiOptimizationBridgeClient;
import com.wms.analytics.ai.dto.IngestDemandHistoryRequest;
import com.wms.analytics.ai.dto.IngestDemandHistoryRequest.DemandDataPoint;
import com.wms.analytics.ai.dto.RunDemandForecastRequest;
import com.wms.analytics.ai.dto.RunSafetyStockOptimizationRequest;
import com.wms.analytics.ai.model.DynamicSafetyStockRecommendation;
import com.wms.analytics.ai.model.SkuDailyDemandHistory;
import com.wms.analytics.ai.model.SkuDemandForecast;
import com.wms.analytics.ai.model.SkuDemandForecast.DailyForecastPoint;
import com.wms.analytics.ai.model.WarehouseAnomalyFinding;
import com.wms.analytics.ai.repository.DynamicSafetyStockRepository;
import com.wms.analytics.ai.repository.SkuDailyDemandHistoryRepository;
import com.wms.analytics.ai.repository.SkuDemandForecastRepository;
import com.wms.analytics.ai.repository.WarehouseAnomalyRepository;
import com.wms.analytics.kpi.client.CrossServiceSnapshotClient;
import com.wms.analytics.kpi.client.CrossServiceSnapshotClient.SnapshotRow;
import com.wms.common.outbox.OutboxPublisher;
import com.wms.common.tenant.TenantContext;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

@Slf4j
@Service
@RequiredArgsConstructor
public class AiPredictiveIntelligenceService {

    private static final String ANALYTICS_TOPIC = "wms.analytics.billing";

    private final SkuDailyDemandHistoryRepository demandHistoryRepository;
    private final SkuDemandForecastRepository forecastRepository;
    private final DynamicSafetyStockRepository safetyStockRepository;
    private final WarehouseAnomalyRepository anomalyRepository;
    private final CrossServiceSnapshotClient snapshotClient;
    private final AiOptimizationBridgeClient bridgeClient;
    private final OutboxPublisher outboxPublisher;

    // --- Demand Observation Ingestion (REST + Kafka Consumer) ---

    @Transactional
    public List<SkuDailyDemandHistory> ingestDemandObservations(IngestDemandHistoryRequest req) {
        String tenantId = TenantContext.getTenantId();
        String warehouseId = requireWarehouseId();

        List<SkuDailyDemandHistory> savedList = new ArrayList<>();
        for (DemandDataPoint dp : req.getObservations()) {
            String sku = dp.getSkuCode().trim();
            SkuDailyDemandHistory hist = demandHistoryRepository
                    .findByTenantIdAndWarehouseIdAndSkuCodeAndDemandDate(tenantId, warehouseId, sku, dp.getDemandDate())
                    .orElseGet(() -> {
                        SkuDailyDemandHistory h = new SkuDailyDemandHistory();
                        h.setTenantId(tenantId);
                        h.setWarehouseId(warehouseId);
                        h.setSkuCode(sku);
                        h.setDemandDate(dp.getDemandDate());
                        return h;
                    });

            if (dp.getSkuDescription() != null && !dp.getSkuDescription().isBlank()) {
                hist.setSkuDescription(dp.getSkuDescription().trim());
            }
            if (dp.getOwnerCustomerCode() != null && !dp.getOwnerCustomerCode().isBlank()) {
                hist.setOwnerCustomerCode(dp.getOwnerCustomerCode().trim());
            }
            hist.setOrderedUnits(round3(hist.getOrderedUnits() + (dp.getOrderedUnits() != null ? dp.getOrderedUnits() : 0.0)));
            hist.setPickedUnits(round3(hist.getPickedUnits() + (dp.getPickedUnits() != null ? dp.getPickedUnits() : 0.0)));
            hist.setBackorderedUnits(round3(hist.getBackorderedUnits() + (dp.getBackorderedUnits() != null ? dp.getBackorderedUnits() : 0.0)));
            hist.setOrderLinesCount(hist.getOrderLinesCount() + (dp.getOrderLinesCount() != null ? dp.getOrderLinesCount() : 0L));
            hist.setShortPickIncidents(hist.getShortPickIncidents() + (dp.getShortPickIncidents() != null ? dp.getShortPickIncidents() : 0L));
            hist.recalculateUnconstrainedDemand();

            savedList.add(demandHistoryRepository.save(hist));
        }
        return savedList;
    }

    @Transactional
    public void recordLiveDemandSignal(
            String tenantId,
            String warehouseId,
            String skuCode,
            double orderedDelta,
            double pickedDelta,
            double backorderedDelta,
            long shortPickDelta) {

        if (skuCode == null || skuCode.isBlank() || "null".equalsIgnoreCase(skuCode)) {
            return;
        }
        LocalDate today = LocalDate.now(ZoneOffset.UTC);
        String sku = skuCode.trim();

        SkuDailyDemandHistory hist = demandHistoryRepository
                .findByTenantIdAndWarehouseIdAndSkuCodeAndDemandDate(tenantId, warehouseId, sku, today)
                .orElseGet(() -> {
                    SkuDailyDemandHistory h = new SkuDailyDemandHistory();
                    h.setTenantId(tenantId);
                    h.setWarehouseId(warehouseId);
                    h.setSkuCode(sku);
                    h.setDemandDate(today);
                    return h;
                });

        hist.setOrderedUnits(round3(hist.getOrderedUnits() + orderedDelta));
        hist.setPickedUnits(round3(hist.getPickedUnits() + pickedDelta));
        hist.setBackorderedUnits(round3(hist.getBackorderedUnits() + backorderedDelta));
        hist.setOrderLinesCount(hist.getOrderLinesCount() + (orderedDelta > 0.0 ? 1L : 0L));
        hist.setShortPickIncidents(hist.getShortPickIncidents() + shortPickDelta);
        hist.recalculateUnconstrainedDemand();
        demandHistoryRepository.save(hist);
    }

    // --- Holt Double Exponential Smoothing Demand Forecast & ABC-XYZ Segmentation ---

    @Transactional
    public List<SkuDemandForecast> generateDemandForecasts(RunDemandForecastRequest req) {
        String tenantId = TenantContext.getTenantId();
        String warehouseId = requireWarehouseId();

        int windowDays = req.getTrainingWindowDays() != null && req.getTrainingWindowDays() > 0
                ? req.getTrainingWindowDays()
                : 30;
        int horizonDays = req.getHorizonDays() != null && req.getHorizonDays() > 0
                ? req.getHorizonDays()
                : 14;
        double alpha = clamp(req.getAlphaLevelSmoothing() != null ? req.getAlphaLevelSmoothing() : 0.35, 0.05, 0.95);
        double beta = clamp(req.getBetaTrendSmoothing() != null ? req.getBetaTrendSmoothing() : 0.15, 0.01, 0.90);

        LocalDate today = LocalDate.now(ZoneOffset.UTC);
        LocalDate startDate = today.minusDays(windowDays - 1L);

        List<SnapshotRow> balances = snapshotClient.fetchInventoryBalances(tenantId, warehouseId);
        Map<String, Double> availBySku = new HashMap<>();
        Map<String, Double> inTransitBySku = new HashMap<>();
        Map<String, String> descBySku = new HashMap<>();
        Map<String, String> ownerBySku = new HashMap<>();
        Set<String> candidateSkus = new LinkedHashSet<>();

        for (SnapshotRow bal : balances) {
            String sku = str(bal.get("skuCode"));
            if (sku.isBlank()) continue;
            candidateSkus.add(sku);
            availBySku.merge(sku, parseDouble(bal.get("availableQty")), Double::sum);
            inTransitBySku.merge(sku, parseDouble(bal.get("inTransitQty")), Double::sum);
            if (!str(bal.get("skuDescription")).isBlank()) {
                descBySku.putIfAbsent(sku, str(bal.get("skuDescription")));
            }
            if (!str(bal.get("ownerCustomerCode")).isBlank()) {
                ownerBySku.putIfAbsent(sku, str(bal.get("ownerCustomerCode")));
            }
        }

        List<SkuDailyDemandHistory> allHistory = demandHistoryRepository
                .findByTenantIdAndWarehouseIdAndDemandDateBetweenOrderByDemandDateAsc(
                        tenantId, warehouseId, startDate, today);

        Map<String, List<SkuDailyDemandHistory>> historyBySku = allHistory.stream()
                .collect(Collectors.groupingBy(SkuDailyDemandHistory::getSkuCode));
        candidateSkus.addAll(historyBySku.keySet());

        if (req.getSkuCode() != null && !req.getSkuCode().isBlank()) {
            candidateSkus = Set.of(req.getSkuCode().trim());
        }

        List<SkuDemandForecast> forecasts = new ArrayList<>();
        Instant now = Instant.now();

        for (String sku : candidateSkus) {
            List<SkuDailyDemandHistory> series = historyBySku.getOrDefault(sku, List.of());
            Map<LocalDate, Double> demandByDay = new HashMap<>();
            for (SkuDailyDemandHistory h : series) {
                demandByDay.put(h.getDemandDate(), h.getUnconstrainedDemandUnits());
                if (h.getSkuDescription() != null && !h.getSkuDescription().isBlank()) {
                    descBySku.putIfAbsent(sku, h.getSkuDescription());
                }
            }

            // Build dense daily series from first observed day (or last 7 days if sparse) through today
            LocalDate effectiveStart = series.isEmpty()
                    ? today.minusDays(6)
                    : series.getFirst().getDemandDate();
            int nDays = (int) Math.max(1L, ChronoUnit.DAYS.between(effectiveStart, today) + 1L);

            List<Double> values = new ArrayList<>(nDays);
            for (int i = 0; i < nDays; i++) {
                LocalDate d = effectiveStart.plusDays(i);
                values.add(demandByDay.getOrDefault(d, 0.0));
            }

            double sum = values.stream().mapToDouble(Double::doubleValue).sum();
            double mean = sum / nDays;
            double variance = values.stream()
                    .mapToDouble(v -> Math.pow(v - mean, 2))
                    .sum() / Math.max(1, nDays);
            double stdDev = Math.sqrt(variance);
            double cv = mean > 0.001 ? (stdDev / mean) : 0.0;

            // Holt's Double Exponential Smoothing (Level L_t, Trend T_t)
            double level = values.getFirst();
            double trend = nDays > 1 ? (values.get(1) - values.get(0)) : 0.0;
            for (int t = 1; t < nDays; t++) {
                double y = values.get(t);
                double prevLevel = level;
                level = alpha * y + (1.0 - alpha) * (level + trend);
                trend = beta * (level - prevLevel) + (1.0 - beta) * trend;
            }

            double p50Daily = Math.max(0.0, level + trend);
            double p95Daily = Math.max(p50Daily, p50Daily + 1.645 * stdDev);
            double horizonSum = 0.0;
            List<DailyForecastPoint> curve = new ArrayList<>(horizonDays);

            for (int h = 1; h <= horizonDays; h++) {
                double pred = Math.max(0.0, level + (h * trend));
                double upper = Math.max(pred, pred + (1.645 * stdDev * Math.sqrt(1.0 + 0.05 * h)));
                horizonSum += pred;

                DailyForecastPoint pt = new DailyForecastPoint();
                pt.setDate(today.plusDays(h));
                pt.setPredictedUnitsP50(round2(pred));
                pt.setUpperBoundP95(round2(upper));
                curve.add(pt);
            }

            String xyzClass = cv <= 0.25 ? "X" : (cv <= 0.60 ? "Y" : "Z");
            String trendDir;
            if (mean > 0.0 && trend > 0.15 * mean) {
                trendDir = "SURGING";
            } else if (trend > 0.02 * Math.max(1.0, mean)) {
                trendDir = "GROWING";
            } else if (trend < -0.05 * Math.max(1.0, mean)) {
                trendDir = "DECLINING";
            } else {
                trendDir = "STABLE";
            }

            double avail = availBySku.getOrDefault(sku, 0.0);
            double inTransit = inTransitBySku.getOrDefault(sku, 0.0);
            double dos = p50Daily > 0.01 ? round1((avail + inTransit) / p50Daily) : 999.0;

            SkuDemandForecast fcst = new SkuDemandForecast();
            fcst.setTenantId(tenantId);
            fcst.setWarehouseId(warehouseId);
            fcst.setForecastNumber("FCT-" + UUID.randomUUID().toString().substring(0, 8).toUpperCase());
            fcst.setSkuCode(sku);
            fcst.setSkuDescription(descBySku.getOrDefault(sku, sku));
            fcst.setOwnerCustomerCode(ownerBySku.get(sku));
            fcst.setForecastGeneratedDate(today);
            fcst.setHorizonDays(horizonDays);
            fcst.setTrainingWindowDays(windowDays);
            fcst.setXyzVolatilityClass(xyzClass);
            fcst.setMeanDailyDemand(round2(mean));
            fcst.setStdDevDailyDemand(round2(stdDev));
            fcst.setCoefficientOfVariation(round2(cv));
            fcst.setSmoothedLevel(round2(level));
            fcst.setDailyTrendSlope(round3(trend));
            fcst.setTrendDirection(trendDir);
            fcst.setProjectedDailyDemandP50(round2(p50Daily));
            fcst.setProjectedDailyDemandP95(round2(p95Daily));
            fcst.setTotalProjectedHorizonUnits(round2(horizonSum));
            fcst.setCurrentAvailableQty(round3(avail));
            fcst.setCurrentInTransitQty(round3(inTransit));
            fcst.setEstimatedDaysOfSupply(dos);
            fcst.setDailyCurve(curve);
            fcst.setGeneratedAt(now);

            forecasts.add(fcst);
        }

        // Assign Pareto ABC volume classes across the generated forecast set
        forecasts.sort(Comparator.comparingDouble(SkuDemandForecast::getProjectedDailyDemandP50).reversed());
        double totalDailyVolume = forecasts.stream().mapToDouble(SkuDemandForecast::getProjectedDailyDemandP50).sum();
        double cumulative = 0.0;

        for (int i = 0; i < forecasts.size(); i++) {
            SkuDemandForecast f = forecasts.get(i);
            cumulative += f.getProjectedDailyDemandP50();
            double sharePct = totalDailyVolume > 0.0 ? (cumulative / totalDailyVolume) * 100.0 : 100.0;
            String abc;
            if (f.getProjectedDailyDemandP50() > 0.0 && (i == 0 || sharePct <= 80.0)) {
                abc = "A";
            } else if (f.getProjectedDailyDemandP50() > 0.0 && sharePct <= 95.0) {
                abc = "B";
            } else {
                abc = "C";
            }
            f.setAbcVolumeClass(abc);
            f.setCombinedAbcXyzSegment(abc + f.getXyzVolatilityClass());
        }

        List<SkuDemandForecast> saved = forecastRepository.saveAll(forecasts);

        outboxPublisher.recordEvent(
                tenantId,
                "SkuDemandForecast",
                saved.isEmpty() ? warehouseId : saved.getFirst().getId(),
                "AI_DEMAND_FORECAST_GENERATED",
                ANALYTICS_TOPIC,
                Map.ofEntries(
                        Map.entry("tenantId", tenantId),
                        Map.entry("warehouseId", warehouseId),
                        Map.entry("skusForecastedCount", saved.size()),
                        Map.entry("horizonDays", horizonDays),
                        Map.entry("generatedDate", today.toString())
                )
        );
        return saved;
    }

    // --- Dynamic Safety Stock, Reorder Point & Min/Max Pick-Face Optimization ---

    @Transactional
    public List<DynamicSafetyStockRecommendation> computeDynamicSafetyStock(RunSafetyStockOptimizationRequest req) {
        String tenantId = TenantContext.getTenantId();
        String warehouseId = requireWarehouseId();

        List<SkuDemandForecast> forecasts = forecastRepository
                .findByTenantIdAndWarehouseIdOrderByProjectedDailyDemandP50Desc(tenantId, warehouseId);
        if (forecasts.isEmpty()) {
            forecasts = generateDemandForecasts(new RunDemandForecastRequest());
        }

        // Deduplicate latest forecast per SKU
        Map<String, SkuDemandForecast> latestBySku = new LinkedHashMap<>();
        for (SkuDemandForecast f : forecasts) {
            if (req.getSkuCode() != null && !req.getSkuCode().isBlank()
                    && !req.getSkuCode().trim().equalsIgnoreCase(f.getSkuCode())) {
                continue;
            }
            latestBySku.putIfAbsent(f.getSkuCode(), f);
        }

        // Fetch existing ReplenishmentRules from Module 11 (wms-putaway-service)
        Map<String, SnapshotRow> existingRuleBySku = new HashMap<>();
        for (SnapshotRow r : bridgeClient.fetchReplenishmentRules(tenantId, warehouseId)) {
            String sku = str(r.get("skuCode"));
            if (!sku.isBlank()) {
                existingRuleBySku.putIfAbsent(sku, r);
            }
        }

        double leadTime = req.getDefaultLeadTimeDays() != null ? req.getDefaultLeadTimeDays() : 3.0;
        double leadTimeStdDev = req.getLeadTimeStdDevDays() != null ? req.getLeadTimeStdDevDays() : 0.5;

        List<DynamicSafetyStockRecommendation> recommendations = new ArrayList<>();
        Instant now = Instant.now();

        for (SkuDemandForecast fcst : latestBySku.values()) {
            String abc = fcst.getAbcVolumeClass() != null ? fcst.getAbcVolumeClass() : "C";
            double servicePct = switch (abc) {
                case "A" -> req.getClassAServiceLevelPct() != null ? req.getClassAServiceLevelPct() : 99.0;
                case "B" -> req.getClassBServiceLevelPct() != null ? req.getClassBServiceLevelPct() : 95.0;
                default -> req.getClassCServiceLevelPct() != null ? req.getClassCServiceLevelPct() : 90.0;
            };
            double zScore = serviceLevelToZScore(servicePct);

            double dBar = Math.max(0.1, fcst.getProjectedDailyDemandP50());
            double sigmaD = Math.max(0.05, fcst.getStdDevDailyDemand());

            // King's Safety Stock Formula: Z * sqrt(L * sigma_d^2 + d_bar^2 * sigma_L^2)
            double combinedVariance = (leadTime * Math.pow(sigmaD, 2)) + (Math.pow(dBar, 2) * Math.pow(leadTimeStdDev, 2));
            double safetyStock = Math.max(1.0, Math.ceil(zScore * Math.sqrt(combinedVariance)));
            double reorderPoint = Math.ceil((dBar * leadTime) + safetyStock);

            // Pick-face forward bin sizing: Min = 2 days demand + 50% safety stock; Max = 7 days demand + safety stock
            double recPickMin = Math.max(1.0, Math.ceil((dBar * 2.0) + (safetyStock * 0.5)));
            double recPickMax = Math.max(recPickMin + 2.0, Math.ceil((dBar * 7.0) + safetyStock));
            double recOrderQty = Math.max(1.0, Math.ceil(dBar * 10.0));

            SnapshotRow existingRule = existingRuleBySku.get(fcst.getSkuCode());
            String pickFaceLoc = existingRule != null && !str(existingRule.get("pickFaceLocationCode")).isBlank()
                    ? str(existingRule.get("pickFaceLocationCode"))
                    : "Z-PICK-A01-B1";
            double currMin = existingRule != null ? parseDouble(existingRule.get("minThresholdQty")) : 0.0;
            double currMax = existingRule != null ? parseDouble(existingRule.get("maxCapacityQty")) : 0.0;

            double netPosition = fcst.getCurrentAvailableQty() + fcst.getCurrentInTransitQty();
            boolean triggerReorder = netPosition <= reorderPoint;

            DynamicSafetyStockRecommendation rec = new DynamicSafetyStockRecommendation();
            rec.setTenantId(tenantId);
            rec.setWarehouseId(warehouseId);
            rec.setRecommendationNumber("SSR-" + UUID.randomUUID().toString().substring(0, 8).toUpperCase());
            rec.setSkuCode(fcst.getSkuCode());
            rec.setSkuDescription(fcst.getSkuDescription());
            rec.setCombinedAbcXyzSegment(fcst.getCombinedAbcXyzSegment());
            rec.setTargetServiceLevelPct(servicePct);
            rec.setZScoreApplied(zScore);
            rec.setSupplierLeadTimeDays(leadTime);
            rec.setLeadTimeStdDevDays(leadTimeStdDev);
            rec.setPickFaceLocationCode(pickFaceLoc);
            rec.setCurrentMinThresholdQty(currMin);
            rec.setCurrentMaxCapacityQty(currMax);
            rec.setRecommendedSafetyStockQty(safetyStock);
            rec.setRecommendedReorderPointQty(reorderPoint);
            rec.setRecommendedPickFaceMinQty(recPickMin);
            rec.setRecommendedPickFaceMaxQty(recPickMax);
            rec.setRecommendedReplenishOrderQty(recOrderQty);
            rec.setCurrentAvailableQty(fcst.getCurrentAvailableQty());
            rec.setCurrentInTransitQty(fcst.getCurrentInTransitQty());
            rec.setReorderTriggeredNow(triggerReorder);
            rec.setRationale(String.format(
                    "Segment %s (%.1f%% SLA, Z=%.2f): P50 demand=%.2f/day, volatility=%s -> SafetyStock=%.0f, ROP=%.0f, PickFace=[%.0f..%.0f]",
                    fcst.getCombinedAbcXyzSegment(), servicePct, zScore, dBar,
                    fcst.getXyzVolatilityClass(), safetyStock, reorderPoint, recPickMin, recPickMax));
            rec.setGeneratedAt(now);
            rec.setStatus("RECOMMENDED");

            if (req.isAutoApplyToReplenishmentRules()) {
                try {
                    bridgeClient.upsertReplenishmentRuleThreshold(
                            tenantId, warehouseId, fcst.getSkuCode(), pickFaceLoc,
                            recPickMin, recPickMax, Math.max(1.0, recPickMax - recPickMin));
                    rec.setAppliedByOperatorId(req.getOperatorId());
                    rec.setAppliedAt(now);
                    rec.setStatus("APPLIED");
                } catch (Exception ex) {
                    log.warn("Could not auto-apply replenishment rule for {}: {}", fcst.getSkuCode(), ex.getMessage());
                }
            }

            recommendations.add(safetyStockRepository.save(rec));
        }

        return recommendations;
    }

    @Transactional
    public DynamicSafetyStockRecommendation applySafetyStockRecommendation(
            String recommendationNumber, String operatorId) {

        String tenantId = TenantContext.getTenantId();
        String warehouseId = requireWarehouseId();

        DynamicSafetyStockRecommendation rec = safetyStockRepository
                .findByTenantIdAndWarehouseIdAndRecommendationNumber(
                        tenantId, warehouseId, recommendationNumber.trim().toUpperCase())
                .orElseThrow(() -> new IllegalArgumentException(
                        "Safety stock recommendation not found: " + recommendationNumber));

        double replenishDelta = Math.max(1.0, rec.getRecommendedPickFaceMaxQty() - rec.getRecommendedPickFaceMinQty());
        bridgeClient.upsertReplenishmentRuleThreshold(
                tenantId,
                warehouseId,
                rec.getSkuCode(),
                rec.getPickFaceLocationCode(),
                rec.getRecommendedPickFaceMinQty(),
                rec.getRecommendedPickFaceMaxQty(),
                replenishDelta
        );

        rec.setAppliedByOperatorId(operatorId != null && !operatorId.isBlank() ? operatorId : "AI_PLANNER");
        rec.setAppliedAt(Instant.now());
        rec.setStatus("APPLIED");
        DynamicSafetyStockRecommendation saved = safetyStockRepository.save(rec);

        outboxPublisher.recordEvent(
                tenantId,
                "DynamicSafetyStockRecommendation",
                saved.getId(),
                "DYNAMIC_SAFETY_STOCK_APPLIED",
                ANALYTICS_TOPIC,
                Map.ofEntries(
                        Map.entry("tenantId", tenantId),
                        Map.entry("warehouseId", warehouseId),
                        Map.entry("recommendationNumber", saved.getRecommendationNumber()),
                        Map.entry("skuCode", saved.getSkuCode()),
                        Map.entry("pickFaceLocationCode", saved.getPickFaceLocationCode()),
                        Map.entry("recommendedPickFaceMinQty", saved.getRecommendedPickFaceMinQty()),
                        Map.entry("recommendedPickFaceMaxQty", saved.getRecommendedPickFaceMaxQty()),
                        Map.entry("appliedBy", saved.getAppliedByOperatorId())
                )
        );
        return saved;
    }

    // --- AI Operational Anomaly & Risk Detection Engine ---

    @Transactional
    public List<WarehouseAnomalyFinding> runAnomalyDetectionScan(int expiryWarningDays, double leadTimeDays) {
        String tenantId = TenantContext.getTenantId();
        String warehouseId = requireWarehouseId();
        LocalDate today = LocalDate.now(ZoneOffset.UTC);
        Instant now = Instant.now();

        List<SnapshotRow> balances = snapshotClient.fetchInventoryBalances(tenantId, warehouseId);
        Map<String, SkuDemandForecast> latestForecasts = new HashMap<>();
        for (SkuDemandForecast f : forecastRepository
                .findByTenantIdAndWarehouseIdOrderByProjectedDailyDemandP50Desc(tenantId, warehouseId)) {
            latestForecasts.putIfAbsent(f.getSkuCode(), f);
        }

        List<WarehouseAnomalyFinding> detected = new ArrayList<>();
        Map<String, Double> totalAvailBySku = new HashMap<>();

        // 1. Inspect LPN/Lot Balances for FEFO Expiry Write-Off Risk & Dead Stock
        for (SnapshotRow bal : balances) {
            double onHand = parseDouble(bal.get("onHandQty"));
            double avail = parseDouble(bal.get("availableQty"));
            if (onHand <= 0.0) {
                continue;
            }
            String sku = str(bal.get("skuCode"));
            String loc = str(bal.get("locationCode"));
            String lpn = str(bal.get("lpn"));
            String lot = str(bal.get("lotNumber"));
            totalAvailBySku.merge(sku, avail, Double::sum);

            SkuDemandForecast fcst = latestForecasts.get(sku);
            double dailyBurn = (fcst != null && fcst.getProjectedDailyDemandP50() > 0.0)
                    ? fcst.getProjectedDailyDemandP50()
                    : 0.0;

            String expiryStr = str(bal.get("expiryDate"));
            if (!expiryStr.isBlank()) {
                try {
                    LocalDate expiryDate = LocalDate.parse(expiryStr);
                    long daysToExpiry = ChronoUnit.DAYS.between(today, expiryDate);
                    if (daysToExpiry <= expiryWarningDays) {
                        double maxSellableBeforeExpiry = Math.max(0.0, daysToExpiry) * dailyBurn;
                        double predictedWriteOff = Math.max(0.0, round2(avail - maxSellableBeforeExpiry));
                        String severity = daysToExpiry <= 5 ? "CRITICAL" : "HIGH";

                        detected.add(saveAnomaly(
                                tenantId, warehouseId, "EXPIRY_FEFO_RISK", severity, 94.5,
                                sku, loc, lpn, lot,
                                String.format("Lot %s of %s expires in %d days (%s)", lot, sku, daysToExpiry, expiryDate),
                                String.format("Available qty %.2f at %s vs projected burn %.2f/day leaves %.2f units at risk of expiry write-off.",
                                        avail, loc, dailyBurn, predictedWriteOff),
                                "Prioritize FEFO allocation, run promotional bundle kitting, or quarantine expired lot.",
                                now,
                                Map.ofEntries(
                                        Map.entry("daysToExpiry", daysToExpiry),
                                        Map.entry("availableQty", avail),
                                        Map.entry("predictedWriteOffQty", predictedWriteOff)
                                )
                        ));
                    }
                } catch (Exception ignored) {
                }
            }
        }

        // 2. Inspect SKU Forecasts for Stockout Imminent Risk & Dead Stock Capital Lock
        for (SkuDemandForecast fcst : latestForecasts.values()) {
            String sku = fcst.getSkuCode();
            double avail = totalAvailBySku.getOrDefault(sku, fcst.getCurrentAvailableQty());
            double dailyDemand = fcst.getProjectedDailyDemandP50();

            if (dailyDemand > 0.25) {
                double dos = avail / dailyDemand;
                if (dos < leadTimeDays) {
                    String severity = dos < 1.0 ? "CRITICAL" : "HIGH";
                    detected.add(saveAnomaly(
                            tenantId, warehouseId, "STOCKOUT_IMMINENT_RISK", severity, 96.0,
                            sku, null, null, null,
                            String.format("Imminent stockout risk on %s (%.1f days of supply remaining)", sku, dos),
                            String.format("Available stock (%.2f) covers %.1f days at %.2f units/day, below %.1f-day lead time.",
                                    avail, dos, dailyDemand, leadTimeDays),
                            "Expedite inbound PO/ASN receiving and trigger immediate reserve-to-pick replenishment.",
                            now,
                            Map.ofEntries(
                                    Map.entry("availableQty", avail),
                                    Map.entry("projectedDailyDemand", dailyDemand),
                                    Map.entry("daysOfSupply", round2(dos)),
                                    Map.entry("leadTimeDays", leadTimeDays)
                            )
                    ));
                }
            } else if (avail >= 50.0 && dailyDemand <= 0.01) {
                detected.add(saveAnomaly(
                        tenantId, warehouseId, "DEAD_STOCK_CAPITAL_LOCK", "MEDIUM", 88.0,
                        sku, null, null, null,
                        String.format("Slow/Dead stock detected on %s (%.0f units with near-zero demand)", sku, avail),
                        "High idle inventory sitting in active storage without outbound movement over training window.",
                        "Evict from Golden-Zone pick faces to high-bay bulk storage or propose vendor return/clearance.",
                        now,
                        Map.ofEntries(
                                Map.entry("idleAvailableQty", avail),
                                Map.entry("projectedDailyDemand", dailyDemand)
                        )
                ));
            }
        }

        // 3. Inspect Trailing 7-Day Demand History for Demand Spike Outliers & Shrinkage / Short-Pick Patterns
        LocalDate weekAgo = today.minusDays(6);
        List<SkuDailyDemandHistory> recentHistory = demandHistoryRepository
                .findByTenantIdAndWarehouseIdAndDemandDateBetweenOrderByDemandDateAsc(
                        tenantId, warehouseId, weekAgo, today);

        Map<String, Long> shortPicksBySku = new HashMap<>();
        Map<String, Double> peakDayBySku = new HashMap<>();

        for (SkuDailyDemandHistory h : recentHistory) {
            shortPicksBySku.merge(h.getSkuCode(), h.getShortPickIncidents() != null ? h.getShortPickIncidents() : 0L, Long::sum);
            peakDayBySku.merge(h.getSkuCode(), h.getUnconstrainedDemandUnits(), Math::max);
        }

        for (Map.Entry<String, Long> spEntry : shortPicksBySku.entrySet()) {
            if (spEntry.getValue() >= 2L) {
                String sku = spEntry.getKey();
                detected.add(saveAnomaly(
                        tenantId, warehouseId, "SHRINKAGE_VARIANCE_PATTERN", "HIGH", 91.5,
                        sku, null, null, null,
                        String.format("Recurring short-pick / phantom inventory pattern on %s (%d incidents in 7d)",
                                sku, spEntry.getValue()),
                        "Multiple short-pick exceptions indicate unrecorded damage, misplacement, or inventory shrinkage.",
                        "Dispatch immediate blind Cycle Count for SKU " + sku + " to reconcile book vs physical stock.",
                        now,
                        Map.ofEntries(
                                Map.entry("shortPickIncidents7d", spEntry.getValue()),
                                Map.entry("skuCode", sku)
                        )
                ));
            }
        }

        for (Map.Entry<String, Double> peakEntry : peakDayBySku.entrySet()) {
            String sku = peakEntry.getKey();
            SkuDemandForecast fcst = latestForecasts.get(sku);
            if (fcst != null && fcst.getStdDevDailyDemand() > 0.1) {
                double zScore = (peakEntry.getValue() - fcst.getMeanDailyDemand()) / fcst.getStdDevDailyDemand();
                if (zScore >= 2.5) {
                    detected.add(saveAnomaly(
                            tenantId, warehouseId, "DEMAND_SPIKE_OUTLIER", "MEDIUM", 89.0,
                            sku, null, null, null,
                            String.format("Statistical demand surge on %s (peak %.1f units, Z-score=%.2f)",
                                    sku, peakEntry.getValue(), zScore),
                            String.format("Single-day demand of %.1f exceeded mean %.1f by %.2f standard deviations.",
                                    peakEntry.getValue(), fcst.getMeanDailyDemand(), zScore),
                            "Re-run dynamic safety stock calculation and promote SKU to Golden-Zone pick face.",
                            now,
                            Map.ofEntries(
                                    Map.entry("peakDailyUnits", peakEntry.getValue()),
                                    Map.entry("baselineMean", fcst.getMeanDailyDemand()),
                                    Map.entry("zScore", round2(zScore))
                            )
                    ));
                }
            }
        }

        return detected;
    }

    /**
     * Executes autonomous remediation for an anomaly (e.g., triggering a blind Cycle Count in Module 13)
     * and marks the anomaly REMEDIATED.
     */
    @Transactional
    public WarehouseAnomalyFinding remediateAnomaly(String anomalyNumber, String operatorId) {
        String tenantId = TenantContext.getTenantId();
        String warehouseId = requireWarehouseId();

        WarehouseAnomalyFinding finding = anomalyRepository
                .findByTenantIdAndWarehouseIdAndAnomalyNumber(tenantId, warehouseId, anomalyNumber.trim().toUpperCase())
                .orElseThrow(() -> new IllegalArgumentException("Warehouse anomaly not found: " + anomalyNumber));

        if ("SHRINKAGE_VARIANCE_PATTERN".equals(finding.getAnomalyType())
                || "STOCKOUT_IMMINENT_RISK".equals(finding.getAnomalyType())) {
            try {
                String countNumber = bridgeClient.triggerTargetedCycleCount(
                        tenantId,
                        warehouseId,
                        finding.getSkuCode(),
                        finding.getLocationCode(),
                        operatorId
                );
                finding.setRemediationDocumentType("CYCLE_COUNT_ORDER");
                finding.setRemediationDocumentNumber(countNumber);
            } catch (Exception ex) {
                log.warn("Cycle count remediation fallback for anomaly {}: {}", anomalyNumber, ex.getMessage());
            }
        }

        finding.setResolvedByOperatorId(operatorId != null && !operatorId.isBlank() ? operatorId : "OP_SUPERVISOR");
        finding.setResolvedAt(Instant.now());
        finding.setStatus("REMEDIATED");

        return anomalyRepository.save(finding);
    }

    public List<SkuDemandForecast> listForecasts() {
        String tenantId = TenantContext.getTenantId();
        String warehouseId = requireWarehouseId();
        return forecastRepository.findByTenantIdAndWarehouseIdOrderByProjectedDailyDemandP50Desc(tenantId, warehouseId);
    }

    public List<DynamicSafetyStockRecommendation> listSafetyStockRecommendations(String status) {
        String tenantId = TenantContext.getTenantId();
        String warehouseId = requireWarehouseId();
        if (status != null && !status.isBlank()) {
            return safetyStockRepository.findByTenantIdAndWarehouseIdAndStatus(
                    tenantId, warehouseId, status.trim().toUpperCase());
        }
        return safetyStockRepository.findByTenantIdAndWarehouseId(tenantId, warehouseId);
    }

    public List<WarehouseAnomalyFinding> listAnomalies(String status) {
        String tenantId = TenantContext.getTenantId();
        String warehouseId = requireWarehouseId();
        if (status != null && !status.isBlank()) {
            return anomalyRepository.findByTenantIdAndWarehouseIdAndStatusOrderByDetectedAtDesc(
                    tenantId, warehouseId, status.trim().toUpperCase());
        }
        return anomalyRepository.findByTenantIdAndWarehouseIdOrderByDetectedAtDesc(tenantId, warehouseId);
    }

    // --- Internal Helpers ---

    private WarehouseAnomalyFinding saveAnomaly(
            String tenantId,
            String warehouseId,
            String type,
            String severity,
            double confidence,
            String skuCode,
            String locationCode,
            String lpn,
            String lotNumber,
            String headline,
            String diagnosis,
            String action,
            Instant detectedAt,
            Map<String, Object> metrics) {

        WarehouseAnomalyFinding finding = new WarehouseAnomalyFinding();
        finding.setTenantId(tenantId);
        finding.setWarehouseId(warehouseId);
        finding.setAnomalyNumber("ANM-" + UUID.randomUUID().toString().substring(0, 8).toUpperCase());
        finding.setAnomalyType(type);
        finding.setSeverity(severity);
        finding.setConfidenceScorePct(confidence);
        finding.setSkuCode(skuCode);
        finding.setLocationCode(locationCode);
        finding.setLpn(lpn);
        finding.setLotNumber(lotNumber);
        finding.setHeadline(headline);
        finding.setDetailedDiagnosis(diagnosis);
        finding.setRecommendedAction(action);
        finding.setDetectedAt(detectedAt);
        finding.setStatus("OPEN");
        finding.setDiagnosticMetrics(metrics);

        WarehouseAnomalyFinding saved = anomalyRepository.save(finding);

        outboxPublisher.recordEvent(
                tenantId,
                "WarehouseAnomalyFinding",
                saved.getId(),
                "AI_ANOMALY_DETECTED",
                ANALYTICS_TOPIC,
                Map.ofEntries(
                        Map.entry("tenantId", tenantId),
                        Map.entry("warehouseId", warehouseId),
                        Map.entry("anomalyNumber", saved.getAnomalyNumber()),
                        Map.entry("anomalyType", type),
                        Map.entry("severity", severity),
                        Map.entry("skuCode", str(skuCode)),
                        Map.entry("headline", headline)
                )
        );
        return saved;
    }

    private double serviceLevelToZScore(double serviceLevelPct) {
        if (serviceLevelPct >= 99.5) return 2.58;
        if (serviceLevelPct >= 99.0) return 2.33;
        if (serviceLevelPct >= 98.0) return 2.05;
        if (serviceLevelPct >= 95.0) return 1.65;
        if (serviceLevelPct >= 90.0) return 1.28;
        return 1.04;
    }

    private double clamp(double v, double min, double max) {
        return Math.max(min, Math.min(max, v));
    }

    private String str(Object val) {
        return (val != null && !"null".equalsIgnoreCase(String.valueOf(val))) ? String.valueOf(val).trim() : "";
    }

    private double parseDouble(Object val) {
        if (val == null || "null".equalsIgnoreCase(String.valueOf(val))) {
            return 0.0;
        }
        try {
            return Double.parseDouble(String.valueOf(val));
        } catch (NumberFormatException ex) {
            return 0.0;
        }
    }

    private double round1(double v) {
        return Math.round(v * 10.0) / 10.0;
    }

    private double round2(double v) {
        return Math.round(v * 100.0) / 100.0;
    }

    private double round3(double v) {
        return Math.round(v * 1000.0) / 1000.0;
    }

    private String requireWarehouseId() {
        String wh = TenantContext.getWarehouseId();
        if (wh == null || wh.isBlank()) {
            throw new IllegalArgumentException("X-Warehouse-Id header is required");
        }
        return wh;
    }
}