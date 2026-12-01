package com.wms.analytics.kpi.service;

import com.wms.analytics.kpi.client.CrossServiceSnapshotClient;
import com.wms.analytics.kpi.client.CrossServiceSnapshotClient.SnapshotRow;
import com.wms.analytics.kpi.dto.ExecutiveDashboardDto;
import com.wms.analytics.kpi.dto.SlaScorecardDto;
import com.wms.analytics.kpi.dto.UtilizationMetricsDto;
import com.wms.analytics.kpi.model.KpiAlertRecord;
import com.wms.analytics.kpi.model.OperatorProductivityMetric;
import com.wms.analytics.kpi.model.WarehouseDailyMetrics;
import com.wms.analytics.kpi.repository.KpiAlertRecordRepository;
import com.wms.analytics.kpi.repository.OperatorProductivityRepository;
import com.wms.analytics.kpi.repository.WarehouseDailyMetricsRepository;
import com.wms.common.tenant.TenantContext;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.Collection;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

@Service
@RequiredArgsConstructor
public class WarehouseAnalyticsService {

    private final WarehouseDailyMetricsRepository dailyMetricsRepository;
    private final OperatorProductivityRepository productivityRepository;
    private final KpiAlertRecordRepository alertRepository;
    private final CrossServiceSnapshotClient snapshotClient;

    // --- CQRS Event Projection Handler ---

    @Transactional
    public void projectDomainEvent(
            String tenantId,
            String warehouseId,
            String eventType,
            Map<String, Object> payload) {

        LocalDate today = LocalDate.now(ZoneOffset.UTC);
        Instant now = Instant.now();

        WarehouseDailyMetrics metrics = dailyMetricsRepository
                .findByTenantIdAndWarehouseIdAndMetricDate(tenantId, warehouseId, today)
                .orElseGet(() -> {
                    WarehouseDailyMetrics m = new WarehouseDailyMetrics();
                    m.setTenantId(tenantId);
                    m.setWarehouseId(warehouseId);
                    m.setMetricDate(today);
                    return m;
                });

        String normalizedType = eventType.trim().toUpperCase();

        switch (normalizedType) {
            case "GRN_COMPLETED" -> {
                metrics.setGrnCompletedCount(metrics.getGrnCompletedCount() + 1);
                double qty = parseDouble(payload.get("totalReceivedQty"));
                metrics.setTotalUnitsReceived(round3(metrics.getTotalUnitsReceived() + qty));
                recordOperatorWork(tenantId, warehouseId, today, extractStr(payload, "receivedBy"),
                        "RECEIVING", 1L, qty, 0L, now);
            }
            case "QC_COMPLETED" -> {
                metrics.setQcInspectionsCompleted(metrics.getQcInspectionsCompleted() + 1);
                double accepted = parseDouble(payload.get("acceptedQty"));
                double rejected = parseDouble(payload.get("rejectedQty"));
                metrics.setQcAcceptedUnits(round3(metrics.getQcAcceptedUnits() + accepted));
                metrics.setQcRejectedUnits(round3(metrics.getQcRejectedUnits() + rejected));
                recordOperatorWork(tenantId, warehouseId, today, extractStr(payload, "inspectedBy"),
                        "QC_INSPECTION", 1L, accepted + rejected, rejected > 0.0 ? 1L : 0L, now);

                if (rejected > 0.0 && (accepted + rejected) > 0.0 && (rejected / (accepted + rejected)) > 0.20) {
                    raiseAlert(tenantId, warehouseId, "QC_REJECTION_ALERT", "HIGH",
                            extractStr(payload, "inspectionNumber"),
                            String.format("High QC rejection rate on SKU %s (rejected %.2f units)",
                                    extractStr(payload, "skuCode"), rejected),
                            payload, now);
                }
            }
            case "PUTAWAY_COMPLETED" -> {
                metrics.setPutawayTasksCompleted(metrics.getPutawayTasksCompleted() + 1);
                double qty = parseDouble(payload.get("quantity"));
                metrics.setTotalUnitsPutaway(round3(metrics.getTotalUnitsPutaway() + qty));
                recordOperatorWork(tenantId, warehouseId, today, extractStr(payload, "completedBy"),
                        "PUTAWAY", 1L, qty, 0L, now);
            }
            case "REPLENISHMENT_COMPLETED" -> {
                metrics.setReplenishmentTasksCompleted(metrics.getReplenishmentTasksCompleted() + 1);
                double qty = parseDouble(payload.get("quantity"));
                metrics.setTotalUnitsReplenished(round3(metrics.getTotalUnitsReplenished() + qty));
                recordOperatorWork(tenantId, warehouseId, today, extractStr(payload, "completedBy"),
                        "REPLENISHMENT", 1L, qty, 0L, now);
            }
            case "CYCLE_COUNT_POSTED" -> {
                metrics.setCycleCountsPosted(metrics.getCycleCountsPosted() + 1);
                double acc = parseDoubleOrDefault(payload.get("inventoryAccuracyPct"), 100.0);
                metrics.setCycleCountAccuracySumPct(round3(metrics.getCycleCountAccuracySumPct() + acc));
                recordOperatorWork(tenantId, warehouseId, today, extractStr(payload, "approvedBy"),
                        "INVENTORY_AUDIT", 1L, 0.0, 0L, now);

                if (acc < 95.0) {
                    raiseAlert(tenantId, warehouseId, "LOW_INVENTORY_ACCURACY", "HIGH",
                            extractStr(payload, "countNumber"),
                            String.format("Cycle count %s recorded %.2f%% accuracy (below 95%% threshold)",
                                    extractStr(payload, "countNumber"), acc),
                            payload, now);
                }
            }
            case "STOCK_TAKE_POSTED" -> {
                metrics.setStockTakesPosted(metrics.getStockTakesPosted() + 1);
                double acc = parseDoubleOrDefault(payload.get("overallInventoryAccuracyPct"), 100.0);
                metrics.setStockTakeAccuracySumPct(round3(metrics.getStockTakeAccuracySumPct() + acc));
                recordOperatorWork(tenantId, warehouseId, today, extractStr(payload, "approvedBy"),
                        "INVENTORY_AUDIT", 1L, parseDouble(payload.get("totalPhysicalCountedUnits")), 0L, now);
            }
            case "STOCK_TRANSFER_COMPLETED" -> {
                metrics.setTransfersCompleted(metrics.getTransfersCompleted() + 1);
                double qty = parseDouble(payload.get("totalReceivedGoodQty"));
                metrics.setTotalUnitsTransferred(round3(metrics.getTotalUnitsTransferred() + qty));
                recordOperatorWork(tenantId, warehouseId, today, extractStr(payload, "completedBy"),
                        "PUTAWAY", 1L, qty, 0L, now);
            }
            case "SALES_ORDER_CREATED", "SALES_ORDER_RELEASED" -> {
                metrics.setOrdersCreatedCount(metrics.getOrdersCreatedCount() + 1);
            }
            case "ORDER_ALLOCATED", "ORDER_PARTIALLY_ALLOCATED" -> {
                metrics.setOrdersAllocatedCount(metrics.getOrdersAllocatedCount() + 1);
            }
            case "ORDER_BACKORDERED" -> {
                metrics.setOrdersBackorderedCount(metrics.getOrdersBackorderedCount() + 1);
                raiseAlert(tenantId, warehouseId, "ORDER_BACKORDER_ALERT", "MEDIUM",
                        extractStr(payload, "orderNumber"),
                        "Order " + extractStr(payload, "orderNumber") + " placed on backorder due to stock shortage",
                        payload, now);
            }
            case "WAVE_RELEASED" -> {
                metrics.setWavesReleasedCount(metrics.getWavesReleasedCount() + 1);
            }
            case "PICK_TASK_COMPLETED" -> {
                metrics.setPickTasksCompleted(metrics.getPickTasksCompleted() + 1);
                double qty = parseDouble(payload.get("totalPickedQty"));
                metrics.setTotalUnitsPicked(round3(metrics.getTotalUnitsPicked() + qty));
                recordOperatorWork(tenantId, warehouseId, today, extractStr(payload, "completedBy"),
                        "PICKING", 1L, qty, 0L, now);
            }
            case "SHORT_PICK_DETECTED" -> {
                metrics.setShortPickExceptionsCount(metrics.getShortPickExceptionsCount() + 1);
                double shortQty = parseDouble(payload.get("shortPickedQty"));
                raiseAlert(tenantId, warehouseId, "SHORT_PICK_ALERT", "HIGH",
                        extractStr(payload, "pickTaskNumber"),
                        String.format("Short-pick of %.2f units on SKU %s at bin %s (reason: %s)",
                                shortQty, extractStr(payload, "skuCode"),
                                extractStr(payload, "locationCode"), extractStr(payload, "reason")),
                        payload, now);
            }
            case "SORT_SESSION_COMPLETED" -> {
                metrics.setSortSessionsCompleted(metrics.getSortSessionsCompleted() + 1);
                double qty = parseDouble(payload.get("totalSortedUnits"));
                recordOperatorWork(tenantId, warehouseId, today, extractStr(payload, "completedBy"),
                        "SORTING", 1L, qty, 0L, now);
            }
            case "CARTON_SEALED" -> {
                metrics.setCartonsSealedCount(metrics.getCartonsSealedCount() + 1);
                recordOperatorWork(tenantId, warehouseId, today, extractStr(payload, "sealedBy"),
                        "PACKING", 1L, 1.0, 0L, now);
            }
            case "ORDER_PACKED" -> {
                metrics.setOrdersPackedCount(metrics.getOrdersPackedCount() + 1);
            }
            case "LABEL_PRINTED" -> {
                metrics.setLabelsPrintedCount(metrics.getLabelsPrintedCount() + 1);
            }
            case "HANDLING_UNIT_STAGED" -> {
                recordOperatorWork(tenantId, warehouseId, today, extractStr(payload, "stagedBy"),
                        "STAGING", 1L, 1.0, 0L, now);
            }
            case "HANDLING_UNIT_LOADED" -> {
                recordOperatorWork(tenantId, warehouseId, today, extractStr(payload, "loadedBy"),
                        "LOADING", 1L, 1.0, 0L, now);
            }
            case "LOADING_MISLOAD_PREVENTED" -> {
                metrics.setLoadingMisloadsPreventedCount(metrics.getLoadingMisloadsPreventedCount() + 1);
                recordOperatorWork(tenantId, warehouseId, today, extractStr(payload, "operatorId"),
                        "LOADING", 0L, 0.0, 1L, now);
                raiseAlert(tenantId, warehouseId, "LOADING_MISLOAD_PREVENTED", "CRITICAL",
                        extractStr(payload, "loadNumber"),
                        String.format("Misload prevented at dock %s: barcode %s rejected for vehicle %s",
                                extractStr(payload, "outboundDockDoorCode"),
                                extractStr(payload, "scannedBarcode"),
                                extractStr(payload, "vehicleNumber")),
                        payload, now);
            }
            case "SHIPMENT_DISPATCHED" -> {
                metrics.setLoadsDispatchedCount(metrics.getLoadsDispatchedCount() + 1);
                long orderCount = payload.get("orderNumbers") instanceof List<?> list ? list.size() : 1L;
                long unitCount = (long) parseDouble(payload.get("totalDispatchedUnits"));
                double weightKg = parseDouble(payload.get("totalDispatchedWeightKg"));
                metrics.setOrdersShippedCount(metrics.getOrdersShippedCount() + orderCount);
                metrics.setHandlingUnitsDispatchedCount(metrics.getHandlingUnitsDispatchedCount() + unitCount);
                metrics.setTotalWeightDispatchedKg(round3(metrics.getTotalWeightDispatchedKg() + weightKg));
                recordOperatorWork(tenantId, warehouseId, today, extractStr(payload, "dispatchedBy"),
                        "LOADING", 1L, unitCount, 0L, now);
            }
            case "RMA_CREATED" -> {
                metrics.setRmasCreatedCount(metrics.getRmasCreatedCount() + 1);
            }
            case "RMA_DISPOSITION_COMPLETED" -> {
                metrics.setRmasDispositionedCount(metrics.getRmasDispositionedCount() + 1);
                double restocked = parseDouble(payload.get("totalRestockedQty"));
                double quarantined = parseDouble(payload.get("totalQuarantinedQty"));
                double scrapped = parseDouble(payload.get("totalScrappedQty"));
                metrics.setRmaRestockedUnits(round3(metrics.getRmaRestockedUnits() + restocked));
                metrics.setRmaQuarantinedUnits(round3(metrics.getRmaQuarantinedUnits() + quarantined));
                metrics.setRmaScrappedUnits(round3(metrics.getRmaScrappedUnits() + scrapped));
                recordOperatorWork(tenantId, warehouseId, today, extractStr(payload, "inspectedBy"),
                        "RETURNS", 1L, restocked + quarantined + scrapped, 0L, now);
            }
            default -> {
                return;
            }
        }

        metrics.setLastEventAt(now);
        dailyMetricsRepository.save(metrics);
    }

    // --- Executive Dashboard & Live Analytics Queries ---

    public ExecutiveDashboardDto buildExecutiveDashboard() {
        String tenantId = TenantContext.getTenantId();
        String warehouseId = requireWarehouseId();
        LocalDate today = LocalDate.now(ZoneOffset.UTC);

        WarehouseDailyMetrics todayMetrics = dailyMetricsRepository
                .findByTenantIdAndWarehouseIdAndMetricDate(tenantId, warehouseId, today)
                .orElseGet(() -> {
                    WarehouseDailyMetrics empty = new WarehouseDailyMetrics();
                    empty.setTenantId(tenantId);
                    empty.setWarehouseId(warehouseId);
                    empty.setMetricDate(today);
                    return empty;
                });

        // 1. Live 5-Bucket Inventory Snapshot
        List<SnapshotRow> balances = snapshotClient.fetchInventoryBalances(tenantId, warehouseId);
        double onHand = 0.0;
        double available = 0.0;
        double reserved = 0.0;
        double blocked = 0.0;
        double inTransit = 0.0;
        Set<String> activeSkus = new HashSet<>();
        Set<String> activeLpns = new HashSet<>();
        Set<String> occupiedBins = new HashSet<>();

        for (SnapshotRow b : balances) {
            double oh = parseDouble(b.get("onHandQty"));
            onHand += oh;
            available += parseDouble(b.get("availableQty"));
            reserved += parseDouble(b.get("reservedQty"));
            blocked += parseDouble(b.get("blockedQty"));
            inTransit += parseDouble(b.get("inTransitQty"));
            if (oh > 0.0) {
                activeSkus.add(String.valueOf(b.get("skuCode")));
                activeLpns.add(String.valueOf(b.get("lpn")));
                occupiedBins.add(String.valueOf(b.get("locationCode")));
            }
        }

        // 2. Live Floor WIP Queues
        int openPutaway = countByExcludedStatuses(
                snapshotClient.fetchPutawayTasks(tenantId, warehouseId), Set.of("COMPLETED", "CANCELLED"));
        int openReplenish = countByExcludedStatuses(
                snapshotClient.fetchReplenishmentTasks(tenantId, warehouseId), Set.of("COMPLETED", "CANCELLED"));
        int openPick = countByExcludedStatuses(
                snapshotClient.fetchPickTasks(tenantId, warehouseId), Set.of("COMPLETED", "SHORT_PICKED", "CANCELLED"));
        int openPack = countByExcludedStatuses(
                snapshotClient.fetchPackSessions(tenantId, warehouseId), Set.of("PACKED_AND_SEALED", "CANCELLED"));
        int openCycleCounts = countByExcludedStatuses(
                snapshotClient.fetchCycleCounts(tenantId, warehouseId), Set.of("APPROVED_AND_POSTED", "CANCELLED"));
        int openRmas = countByExcludedStatuses(
                snapshotClient.fetchRmas(tenantId, warehouseId), Set.of("CLOSED", "CANCELLED"));

        // 3. Space, Dock & Fleet Utilization
        UtilizationMetricsDto utilization = computeUtilization(tenantId, warehouseId, occupiedBins);

        // 4. SLA, Quality & Inventory Accuracy Scorecard
        SlaScorecardDto slaScorecard = computeSlaScorecard(tenantId, warehouseId, todayMetrics);

        // 5. Operator Productivity Leaderboard & Open Alerts
        List<OperatorProductivityMetric> topOperators = productivityRepository
                .findByTenantIdAndWarehouseIdAndMetricDateOrderByUnitsProcessedDesc(tenantId, warehouseId, today)
                .stream()
                .limit(10)
                .toList();

        List<KpiAlertRecord> openAlerts = alertRepository
                .findByTenantIdAndWarehouseIdAndStatusOrderByTriggeredAtDesc(tenantId, warehouseId, "OPEN");

        return ExecutiveDashboardDto.builder()
                .tenantId(tenantId)
                .warehouseId(warehouseId)
                .dashboardDate(today)
                .generatedAt(Instant.now())
                .totalOnHandUnits(round3(onHand))
                .totalAvailableUnits(round3(available))
                .totalReservedUnits(round3(reserved))
                .totalBlockedUnits(round3(blocked))
                .totalInTransitUnits(round3(inTransit))
                .activeSkuCount(activeSkus.size())
                .activeLpnCount(activeLpns.size())
                .openPutawayTasks(openPutaway)
                .openReplenishmentTasks(openReplenish)
                .openPickTasks(openPick)
                .openPackSessions(openPack)
                .openCycleCounts(openCycleCounts)
                .openRmas(openRmas)
                .todayThroughput(todayMetrics)
                .utilization(utilization)
                .slaScorecard(slaScorecard)
                .topOperatorsToday(topOperators)
                .openAlerts(openAlerts)
                .build();
    }

    public UtilizationMetricsDto getUtilizationReport() {
        String tenantId = TenantContext.getTenantId();
        String warehouseId = requireWarehouseId();

        Set<String> occupiedBins = new HashSet<>();
        for (SnapshotRow b : snapshotClient.fetchInventoryBalances(tenantId, warehouseId)) {
            if (parseDouble(b.get("onHandQty")) > 0.0) {
                occupiedBins.add(String.valueOf(b.get("locationCode")));
            }
        }
        return computeUtilization(tenantId, warehouseId, occupiedBins);
    }

    public SlaScorecardDto getSlaScorecard() {
        String tenantId = TenantContext.getTenantId();
        String warehouseId = requireWarehouseId();
        LocalDate today = LocalDate.now(ZoneOffset.UTC);

        WarehouseDailyMetrics todayMetrics = dailyMetricsRepository
                .findByTenantIdAndWarehouseIdAndMetricDate(tenantId, warehouseId, today)
                .orElseGet(WarehouseDailyMetrics::new);

        return computeSlaScorecard(tenantId, warehouseId, todayMetrics);
    }

    public List<WarehouseDailyMetrics> getDailyThroughputTrend(LocalDate fromDate, LocalDate toDate) {
        String tenantId = TenantContext.getTenantId();
        String warehouseId = requireWarehouseId();
        LocalDate end = toDate != null ? toDate : LocalDate.now(ZoneOffset.UTC);
        LocalDate start = fromDate != null ? fromDate : end.minusDays(7);
        return dailyMetricsRepository
                .findByTenantIdAndWarehouseIdAndMetricDateBetweenOrderByMetricDateAsc(tenantId, warehouseId, start, end);
    }

    public List<OperatorProductivityMetric> getOperatorLeaderboard(LocalDate date, String functionalArea) {
        String tenantId = TenantContext.getTenantId();
        String warehouseId = requireWarehouseId();
        LocalDate targetDate = date != null ? date : LocalDate.now(ZoneOffset.UTC);

        if (functionalArea != null && !functionalArea.isBlank()) {
            return productivityRepository
                    .findByTenantIdAndWarehouseIdAndMetricDateAndFunctionalAreaOrderByUnitsProcessedDesc(
                            tenantId, warehouseId, targetDate, functionalArea.trim().toUpperCase());
        }
        return productivityRepository
                .findByTenantIdAndWarehouseIdAndMetricDateOrderByUnitsProcessedDesc(tenantId, warehouseId, targetDate);
    }

    public List<KpiAlertRecord> listAlerts(String status) {
        String tenantId = TenantContext.getTenantId();
        String warehouseId = requireWarehouseId();
        if (status != null && !status.isBlank()) {
            return alertRepository.findByTenantIdAndWarehouseIdAndStatusOrderByTriggeredAtDesc(
                    tenantId, warehouseId, status.trim().toUpperCase());
        }
        return alertRepository.findByTenantIdAndWarehouseIdOrderByTriggeredAtDesc(tenantId, warehouseId);
    }

    @Transactional
    public KpiAlertRecord acknowledgeAlert(String alertNumber, String operatorId) {
        String tenantId = TenantContext.getTenantId();
        String warehouseId = requireWarehouseId();
        KpiAlertRecord alert = alertRepository
                .findByTenantIdAndWarehouseIdAndAlertNumber(tenantId, warehouseId, alertNumber)
                .orElseThrow(() -> new IllegalArgumentException("Alert not found: " + alertNumber));
        alert.setStatus("ACKNOWLEDGED");
        alert.setAcknowledgedByOperatorId(operatorId != null && !operatorId.isBlank() ? operatorId : "SUPERVISOR");
        alert.setAcknowledgedAt(Instant.now());
        return alertRepository.save(alert);
    }

    // --- Internal Computation Helpers ---

    private UtilizationMetricsDto computeUtilization(
            String tenantId, String warehouseId, Set<String> occupiedBins) {

        List<SnapshotRow> locations = snapshotClient.fetchLocations(tenantId, warehouseId);
        int totalStorageBins = 0;
        double totalWeightCap = 0.0;
        double occupiedWeight = 0.0;

        for (SnapshotRow loc : locations) {
            String locType = loc.get("locationType") != null ? String.valueOf(loc.get("locationType")) : "";
            if ("STORAGE_BIN".equalsIgnoreCase(locType) || "PICK_FACE".equalsIgnoreCase(locType)
                    || "BULK_FLOOR".equalsIgnoreCase(locType)) {
                totalStorageBins++;
                totalWeightCap += parseDouble(loc.get("maxWeightKg"));
                occupiedWeight += parseDouble(loc.get("currentWeightKg"));
            }
        }

        int occupiedCount = Math.min(totalStorageBins, occupiedBins.size());
        if (occupiedCount == 0 && !occupiedBins.isEmpty()) {
            occupiedCount = occupiedBins.size();
        }
        int effectiveTotalBins = Math.max(totalStorageBins, occupiedCount);
        int emptyBins = Math.max(0, effectiveTotalBins - occupiedCount);
        double binOccPct = effectiveTotalBins > 0 ? ((double) occupiedCount / effectiveTotalBins) * 100.0 : 0.0;
        double wtSpacePct = totalWeightCap > 0.0 ? (occupiedWeight / totalWeightCap) * 100.0 : 0.0;

        List<SnapshotRow> stagingManifests = snapshotClient.fetchStagingManifests(tenantId, warehouseId);
        int activeStagingLanes = 0;
        int unitsInStaging = 0;
        for (SnapshotRow stg : stagingManifests) {
            String st = String.valueOf(stg.getOrDefault("status", ""));
            if (!"ASSIGNED_TO_LOAD".equalsIgnoreCase(st) && !"CANCELLED".equalsIgnoreCase(st)) {
                activeStagingLanes++;
                unitsInStaging += (int) parseDouble(stg.get("totalStagedUnits"));
            }
        }

        List<SnapshotRow> loads = snapshotClient.fetchTruckLoads(tenantId, warehouseId);
        int activeLoads = 0;
        Set<String> occupiedDockDoors = new HashSet<>();
        double wtUtilSum = 0.0;
        double volUtilSum = 0.0;
        double pltUtilSum = 0.0;

        for (SnapshotRow ld : loads) {
            String st = String.valueOf(ld.getOrDefault("status", ""));
            if (!"CANCELLED".equalsIgnoreCase(st)) {
                activeLoads++;
                wtUtilSum += parseDouble(ld.get("weightUtilizationPct"));
                volUtilSum += parseDouble(ld.get("volumeUtilizationPct"));
                pltUtilSum += parseDouble(ld.get("palletUtilizationPct"));
                if (Set.of("DOCKED_FOR_LOADING", "LOADING_IN_PROGRESS", "LOADED_VERIFIED").contains(st.toUpperCase())) {
                    Object dockObj = ld.get("outboundDockDoorCode");
                    if (dockObj != null && !"null".equalsIgnoreCase(String.valueOf(dockObj))) {
                        occupiedDockDoors.add(String.valueOf(dockObj));
                    }
                }
            }
        }

        double avgTruckWt = activeLoads > 0 ? wtUtilSum / activeLoads : 0.0;
        double avgTruckVol = activeLoads > 0 ? volUtilSum / activeLoads : 0.0;
        double avgTruckPlt = activeLoads > 0 ? pltUtilSum / activeLoads : 0.0;

        return UtilizationMetricsDto.builder()
                .totalStorageBins(effectiveTotalBins)
                .occupiedStorageBins(occupiedCount)
                .emptyStorageBins(emptyBins)
                .binOccupancyPct(round2(binOccPct))
                .totalWeightCapacityKg(round2(totalWeightCap))
                .currentOccupiedWeightKg(round2(occupiedWeight))
                .weightSpaceUtilizationPct(round2(wtSpacePct))
                .activeStagingLanesCount(activeStagingLanes)
                .unitsAwaitingLoadInStaging(unitsInStaging)
                .occupiedOutboundDockDoorsCount(occupiedDockDoors.size())
                .activeTruckLoadsCount(activeLoads)
                .averageTruckWeightUtilizationPct(round2(avgTruckWt))
                .averageTruckVolumeUtilizationPct(round2(avgTruckVol))
                .averageTruckPalletUtilizationPct(round2(avgTruckPlt))
                .build();
    }

    private SlaScorecardDto computeSlaScorecard(
            String tenantId, String warehouseId, WarehouseDailyMetrics todayMetrics) {

        List<SnapshotRow> orders = snapshotClient.fetchSalesOrders(tenantId, warehouseId);
        int totalOrders = 0;
        int shipped = 0;
        int open = 0;
        int onHold = 0;
        int backordered = 0;
        int slaBreachedOpen = 0;
        Instant now = Instant.now();

        for (SnapshotRow ord : orders) {
            String st = String.valueOf(ord.getOrDefault("status", "")).toUpperCase();
            if ("CANCELLED".equals(st)) {
                continue;
            }
            totalOrders++;
            if ("SHIPPED".equals(st)) {
                shipped++;
            } else {
                open++;
                if ("ON_HOLD".equals(st)) onHold++;
                if ("BACKORDERED".equals(st) || "PARTIALLY_ALLOCATED".equals(st)) backordered++;

                Object cutoffObj = ord.get("slaCutoffAt");
                if (cutoffObj != null && !"null".equalsIgnoreCase(String.valueOf(cutoffObj))) {
                    try {
                        Instant cutoff = Instant.parse(String.valueOf(cutoffObj));
                        if (now.isAfter(cutoff)) {
                            slaBreachedOpen++;
                        }
                    } catch (Exception ignored) {
                    }
                }
            }
        }

        double slaCompliance = totalOrders > 0
                ? ((double) (totalOrders - slaBreachedOpen) / totalOrders) * 100.0
                : 100.0;
        double fillRate = totalOrders > 0
                ? ((double) (totalOrders - backordered) / totalOrders) * 100.0
                : 100.0;

        double totalPicked = todayMetrics.getTotalUnitsPicked();
        long shortPicks = todayMetrics.getShortPickExceptionsCount();
        double pickAccuracy = (totalPicked + shortPicks) > 0.0
                ? (totalPicked / (totalPicked + shortPicks)) * 100.0
                : 100.0;

        int returnRateBps = shipped > 0
                ? (int) Math.round(((double) todayMetrics.getRmasCreatedCount() / shipped) * 10000.0)
                : 0;

        return SlaScorecardDto.builder()
                .totalTrackedOrders(totalOrders)
                .shippedOrdersCount(shipped)
                .openOrdersCount(open)
                .onHoldOrdersCount(onHold)
                .backorderedOrdersCount(backordered)
                .slaBreachedOpenOrdersCount(slaBreachedOpen)
                .onTimeSlaCompliancePct(round2(slaCompliance))
                .orderFillRatePct(round2(fillRate))
                .qcFirstPassYieldPct(todayMetrics.getQcPassRatePct())
                .pickAccuracyPct(round2(pickAccuracy))
                .inventoryAccuracyPct(todayMetrics.getAverageInventoryAccuracyPct())
                .loadingMisloadsPrevented((int) todayMetrics.getLoadingMisloadsPreventedCount())
                .returnRateBasisPoints(returnRateBps)
                .build();
    }

    private void recordOperatorWork(
            String tenantId,
            String warehouseId,
            LocalDate date,
            String operatorId,
            String functionalArea,
            long tasksDelta,
            double unitsDelta,
            long errorsDelta,
            Instant timestamp) {

        if (operatorId == null || operatorId.isBlank() || "null".equalsIgnoreCase(operatorId)
                || "SYSTEM".equalsIgnoreCase(operatorId)) {
            return;
        }
        String op = operatorId.trim();
        OperatorProductivityMetric metric = productivityRepository
                .findByTenantIdAndWarehouseIdAndMetricDateAndOperatorIdAndFunctionalArea(
                        tenantId, warehouseId, date, op, functionalArea)
                .orElseGet(() -> {
                    OperatorProductivityMetric m = new OperatorProductivityMetric();
                    m.setTenantId(tenantId);
                    m.setWarehouseId(warehouseId);
                    m.setMetricDate(date);
                    m.setOperatorId(op);
                    m.setFunctionalArea(functionalArea);
                    m.setFirstActiveAt(timestamp);
                    return m;
                });

        metric.setTasksOrScansCompleted(metric.getTasksOrScansCompleted() + tasksDelta);
        metric.setUnitsProcessed(round3(metric.getUnitsProcessed() + unitsDelta));
        metric.setExceptionsOrErrorsCount(metric.getExceptionsOrErrorsCount() + errorsDelta);
        metric.setLastActiveAt(timestamp);
        productivityRepository.save(metric);
    }

    private void raiseAlert(
            String tenantId,
            String warehouseId,
            String category,
            String severity,
            String refDoc,
            String message,
            Map<String, Object> context,
            Instant timestamp) {

        KpiAlertRecord alert = new KpiAlertRecord();
        alert.setTenantId(tenantId);
        alert.setWarehouseId(warehouseId);
        alert.setAlertNumber("ALT-" + UUID.randomUUID().toString().substring(0, 8).toUpperCase());
        alert.setAlertCategory(category);
        alert.setSeverity(severity);
        alert.setReferenceDocumentNumber(refDoc);
        alert.setSummaryMessage(message);
        alert.setTriggeredAt(timestamp);
        alert.setStatus("OPEN");
        alert.setContextData(context);
        alertRepository.save(alert);
    }

    private int countByExcludedStatuses(List<SnapshotRow> rows, Collection<String> excludedStatuses) {
        int count = 0;
        for (SnapshotRow row : rows) {
            Object statusObj = row.get("status");
            String status = statusObj != null ? String.valueOf(statusObj).toUpperCase() : "";
            if (!excludedStatuses.contains(status)) {
                count++;
            }
        }
        return count;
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

    private double parseDoubleOrDefault(Object val, double fallback) {
        if (val == null || "null".equalsIgnoreCase(String.valueOf(val))) {
            return fallback;
        }
        try {
            return Double.parseDouble(String.valueOf(val));
        } catch (NumberFormatException ex) {
            return fallback;
        }
    }

    private String extractStr(Map<String, Object> map, String key) {
        Object val = map.get(key);
        return (val != null && !"null".equalsIgnoreCase(String.valueOf(val))) ? String.valueOf(val) : "";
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