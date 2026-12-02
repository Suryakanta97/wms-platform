package com.wms.putaway.slotting.service;

import com.wms.common.outbox.OutboxPublisher;
import com.wms.common.tenant.TenantContext;
import com.wms.putaway.slotting.client.SlottingDataClient;
import com.wms.putaway.slotting.client.SlottingDataClient.SnapshotRow;
import com.wms.putaway.slotting.dto.ExecuteSlottingMovesRequest;
import com.wms.putaway.slotting.dto.RecordPickVelocityRequest;
import com.wms.putaway.slotting.dto.RunSlottingOptimizationRequest;
import com.wms.putaway.slotting.model.SkuVelocityProfile;
import com.wms.putaway.slotting.model.SlottingMoveRecommendation;
import com.wms.putaway.slotting.model.SlottingOptimizationRun;
import com.wms.putaway.slotting.repository.SkuVelocityProfileRepository;
import com.wms.putaway.slotting.repository.SlottingOptimizationRunRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

@Slf4j
@Service
@RequiredArgsConstructor
public class SlottingOptimizationService {

    private static final String PUTAWAY_TOPIC = "wms.putaway.tasks";

    private final SkuVelocityProfileRepository velocityRepository;
    private final SlottingOptimizationRunRepository runRepository;
    private final SlottingDataClient dataClient;
    private final OutboxPublisher outboxPublisher;

    // --- Pick Velocity & Pareto ABC Classification ---

    @Transactional
    public SkuVelocityProfile recordPickActivity(RecordPickVelocityRequest req) {
        String tenantId = TenantContext.getTenantId();
        String warehouseId = requireWarehouseId();

        String sku = req.getSkuCode().trim();
        SkuVelocityProfile profile = velocityRepository
                .findByTenantIdAndWarehouseIdAndSkuCode(tenantId, warehouseId, sku)
                .orElseGet(() -> {
                    SkuVelocityProfile p = new SkuVelocityProfile();
                    p.setTenantId(tenantId);
                    p.setWarehouseId(warehouseId);
                    p.setSkuCode(sku);
                    return p;
                });

        if (req.getSkuDescription() != null && !req.getSkuDescription().isBlank()) {
            profile.setSkuDescription(req.getSkuDescription().trim());
        }
        if (req.getOwnerCustomerCode() != null && !req.getOwnerCustomerCode().isBlank()) {
            profile.setOwnerCustomerCode(req.getOwnerCustomerCode().trim());
        }

        long updatedHits = profile.getRollingPickHits() + req.getPickHits();
        double updatedUnits = round3(profile.getRollingUnitsPicked() + req.getUnitsPicked());
        profile.setRollingPickHits(updatedHits);
        profile.setRollingUnitsPicked(updatedUnits);
        profile.setAverageQtyPerPick(updatedHits > 0 ? round2(updatedUnits / updatedHits) : 0.0);
        profile.setDailyPickVelocity(round2(Math.max(1.0, updatedHits / 7.0)));
        profile.setLastPickedAt(Instant.now());

        if (req.getCoPickedSkuCodes() != null && !req.getCoPickedSkuCodes().isEmpty()) {
            Set<String> affinities = new LinkedHashSet<>(profile.getCoLocatedAffinitySkus());
            for (String coSku : req.getCoPickedSkuCodes()) {
                if (coSku != null && !coSku.isBlank() && !coSku.equalsIgnoreCase(sku)) {
                    affinities.add(coSku.trim());
                }
            }
            profile.setCoLocatedAffinitySkus(new ArrayList<>(affinities).stream().limit(10).toList());
        }

        return velocityRepository.save(profile);
    }

    /**
     * Recomputes Pareto ABC Velocity Classes (A: top 80% pick hits, B: next 15%, C: bottom 5%)
     * across all active SKUs in the warehouse, incorporating completed pick tasks and live inventory.
     */
    @Transactional
    public List<SkuVelocityProfile> recalculateParetoAbcClassifications() {
        String tenantId = TenantContext.getTenantId();
        String warehouseId = requireWarehouseId();

        // 1. Seed any active inventory SKUs that don't yet have a velocity profile
        List<SnapshotRow> balances = dataClient.fetchInventoryBalances(tenantId, warehouseId);
        for (SnapshotRow bal : balances) {
            if (parseDouble(bal.get("onHandQty")) <= 0.0) {
                continue;
            }
            String sku = str(bal.get("skuCode"));
            if (!sku.isBlank() && velocityRepository.findByTenantIdAndWarehouseIdAndSkuCode(tenantId, warehouseId, sku).isEmpty()) {
                SkuVelocityProfile p = new SkuVelocityProfile();
                p.setTenantId(tenantId);
                p.setWarehouseId(warehouseId);
                p.setSkuCode(sku);
                p.setSkuDescription(str(bal.get("skuDescription")));
                p.setOwnerCustomerCode(str(bal.get("ownerCustomerCode")));
                p.setRollingPickHits(0L);
                p.setRollingUnitsPicked(0.0);
                velocityRepository.save(p);
            }
        }

        List<SkuVelocityProfile> allProfiles = velocityRepository
                .findByTenantIdAndWarehouseIdOrderByRollingPickHitsDesc(tenantId, warehouseId);

        if (allProfiles.isEmpty()) {
            return List.of();
        }

        long grandTotalHits = allProfiles.stream().mapToLong(SkuVelocityProfile::getRollingPickHits).sum();
        Instant now = Instant.now();

        if (grandTotalHits == 0L) {
            for (SkuVelocityProfile p : allProfiles) {
                p.setAbcVelocityClass("C");
                p.setCumulativeHitSharePct(100.0);
                p.setRecommendedErgonomicTier("HIGH_BAY");
                p.setLastClassifiedAt(now);
            }
            return velocityRepository.saveAll(allProfiles);
        }

        long cumulativeHits = 0L;
        for (int i = 0; i < allProfiles.size(); i++) {
            SkuVelocityProfile p = allProfiles.get(i);
            cumulativeHits += p.getRollingPickHits();
            double sharePct = ((double) cumulativeHits / grandTotalHits) * 100.0;
            p.setCumulativeHitSharePct(round2(sharePct));

            // First SKU with hits is always at least CLASS_A; remaining follow 80/95 Pareto thresholds
            if (p.getRollingPickHits() > 0 && (i == 0 || sharePct <= 80.0)) {
                p.setAbcVelocityClass("A");
                p.setRecommendedErgonomicTier("GOLDEN_ZONE");
            } else if (p.getRollingPickHits() > 0 && sharePct <= 95.0) {
                p.setAbcVelocityClass("B");
                p.setRecommendedErgonomicTier("LOWER_REACH");
            } else {
                p.setAbcVelocityClass("C");
                p.setRecommendedErgonomicTier("HIGH_BAY");
            }
            p.setLastClassifiedAt(now);
        }

        return velocityRepository.saveAll(allProfiles);
    }

    public List<SkuVelocityProfile> listVelocityProfiles(String abcClass) {
        String tenantId = TenantContext.getTenantId();
        String warehouseId = requireWarehouseId();
        if (abcClass != null && !abcClass.isBlank()) {
            return velocityRepository.findByTenantIdAndWarehouseIdAndAbcVelocityClassOrderByRollingPickHitsDesc(
                    tenantId, warehouseId, abcClass.trim().toUpperCase());
        }
        return velocityRepository.findByTenantIdAndWarehouseIdOrderByRollingPickHitsDesc(tenantId, warehouseId);
    }

    // --- Slotting Optimization Simulation & Move Generation ---

    @Transactional
    public SlottingOptimizationRun runSlottingOptimization(RunSlottingOptimizationRequest req) {
        String tenantId = TenantContext.getTenantId();
        String warehouseId = requireWarehouseId();

        if (req.isRecalculateAbcBeforeRun()) {
            recalculateParetoAbcClassifications();
        }

        Map<String, SkuVelocityProfile> velocityBySku = new HashMap<>();
        for (SkuVelocityProfile p : velocityRepository
                .findByTenantIdAndWarehouseIdOrderByRollingPickHitsDesc(tenantId, warehouseId)) {
            velocityBySku.put(p.getSkuCode(), p);
        }

        List<SnapshotRow> locations = dataClient.fetchStorageLocations(tenantId, warehouseId);
        List<SnapshotRow> balances = dataClient.fetchInventoryBalances(tenantId, warehouseId);

        Map<String, String> binTierMap = new HashMap<>();
        Set<String> occupiedBins = new HashSet<>();
        List<String> emptyGoldenZoneBins = new ArrayList<>();
        List<String> emptyReserveHighBayBins = new ArrayList<>();

        for (SnapshotRow bal : balances) {
            if (parseDouble(bal.get("onHandQty")) > 0.0) {
                occupiedBins.add(str(bal.get("locationCode")));
            }
        }

        for (SnapshotRow loc : locations) {
            String locCode = str(loc.get("locationCode"));
            String locType = str(loc.get("locationType"));
            if (locCode.isBlank()) {
                continue;
            }
            if (!"STORAGE_BIN".equalsIgnoreCase(locType) && !"PICK_FACE".equalsIgnoreCase(locType)
                    && !"BULK_FLOOR".equalsIgnoreCase(locType)) {
                continue;
            }
            String tier = classifyBinErgonomicTier(loc);
            binTierMap.put(locCode, tier);

            if (!occupiedBins.contains(locCode)) {
                if ("GOLDEN_ZONE".equals(tier)) {
                    emptyGoldenZoneBins.add(locCode);
                } else if ("HIGH_BAY".equals(tier) || "BULK_FLOOR".equals(tier)) {
                    emptyReserveHighBayBins.add(locCode);
                }
            }
        }

        emptyGoldenZoneBins.sort(String::compareTo);
        emptyReserveHighBayBins.sort(String::compareTo);

        String scope = req.getOptimizationScope() != null
                ? req.getOptimizationScope().trim().toUpperCase()
                : "FULL_WAREHOUSE";
        int maxMoves = req.getMaxRecommendations() != null && req.getMaxRecommendations() > 0
                ? req.getMaxRecommendations()
                : 25;

        List<SlottingMoveRecommendation> recommendations = new ArrayList<>();
        int classACount = 0;
        int classAInGoldenBefore = 0;
        int classAInGoldenAfter = 0;
        int analyzedCount = 0;
        int seq = 1;

        // Sort balances so highest-velocity SKUs get first claim on open Golden-Zone bins
        List<SnapshotRow> sortedBalances = balances.stream()
                .filter(b -> parseDouble(b.get("availableQty")) > 0.0)
                .filter(b -> req.getOwnerCustomerCode() == null || req.getOwnerCustomerCode().isBlank()
                        || req.getOwnerCustomerCode().equalsIgnoreCase(str(b.get("ownerCustomerCode"))))
                .filter(b -> req.getTargetZonePrefix() == null || req.getTargetZonePrefix().isBlank()
                        || str(b.get("locationCode")).toUpperCase().startsWith(req.getTargetZonePrefix().trim().toUpperCase()))
                .sorted(Comparator.comparingLong((SnapshotRow b) -> {
                    SkuVelocityProfile vp = velocityBySku.get(str(b.get("skuCode")));
                    return vp != null ? vp.getRollingPickHits() : 0L;
                }).reversed())
                .toList();

        for (SnapshotRow bal : sortedBalances) {
            analyzedCount++;
            String sku = str(bal.get("skuCode"));
            String locCode = str(bal.get("locationCode"));
            String lpn = str(bal.get("lpn"));
            String uom = str(bal.get("uom"));
            String lot = str(bal.get("lotNumber"));
            double availQty = parseDouble(bal.get("availableQty"));

            SkuVelocityProfile vp = velocityBySku.get(sku);
            String abcClass = vp != null ? vp.getAbcVelocityClass() : "C";
            double dailyVelocity = vp != null ? vp.getDailyPickVelocity() : 0.5;
            String currentTier = binTierMap.getOrDefault(locCode, inferTierFromCode(locCode));

            if ("A".equals(abcClass)) {
                classACount++;
                if ("GOLDEN_ZONE".equals(currentTier)) {
                    classAInGoldenBefore++;
                    classAInGoldenAfter++;
                    continue;
                }

                // Rule 1: Fast-Mover (Class A) currently in High-Bay / Lower-Reach -> move to open Golden Zone
                if (recommendations.size() < maxMoves && !emptyGoldenZoneBins.isEmpty()) {
                    String targetGoldenBin = emptyGoldenZoneBins.removeFirst();
                    double travelSaved = round2(dailyVelocity * 18.5);
                    double priority = round2(Math.min(99.5, 75.0 + dailyVelocity * 2.0));

                    recommendations.add(SlottingMoveRecommendation.builder()
                            .sequenceNumber(seq)
                            .recommendationId(String.format("SLM-%03d", seq++))
                            .optimizationRule("FAST_MOVER_TO_GOLDEN_ZONE")
                            .skuCode(sku)
                            .skuDescription(vp != null ? vp.getSkuDescription() : str(bal.get("skuDescription")))
                            .abcVelocityClass("A")
                            .uom(uom)
                            .lpn(lpn)
                            .lotNumber(lot)
                            .moveQuantity(availQty)
                            .fromLocationCode(locCode)
                            .fromErgonomicTier(currentTier)
                            .toLocationCode(targetGoldenBin)
                            .toErgonomicTier("GOLDEN_ZONE")
                            .priorityScore(priority)
                            .estimatedTravelSavingsMetersPerDay(travelSaved)
                            .rationale(String.format(
                                    "Class A fast mover (%d pick hits) is stored in %s (%s); relocate to ergonomic GOLDEN_ZONE pick face %s",
                                    vp != null ? vp.getRollingPickHits() : 1L, locCode, currentTier, targetGoldenBin))
                            .status("RECOMMENDED")
                            .build());
                    classAInGoldenAfter++;
                }
            } else if ("C".equals(abcClass) && !"FAST_MOVERS_ONLY".equals(scope)) {
                // Rule 2: Slow-Mover (Class C) occupying prime GOLDEN_ZONE bin -> move to HIGH_BAY reserve
                if ("GOLDEN_ZONE".equals(currentTier)
                        && recommendations.size() < maxMoves
                        && !emptyReserveHighBayBins.isEmpty()) {

                    String targetReserveBin = emptyReserveHighBayBins.removeFirst();
                    recommendations.add(SlottingMoveRecommendation.builder()
                            .sequenceNumber(seq)
                            .recommendationId(String.format("SLM-%03d", seq++))
                            .optimizationRule("EVICT_SLOW_MOVER_FROM_GOLDEN")
                            .skuCode(sku)
                            .skuDescription(vp != null ? vp.getSkuDescription() : str(bal.get("skuDescription")))
                            .abcVelocityClass("C")
                            .uom(uom)
                            .lpn(lpn)
                            .lotNumber(lot)
                            .moveQuantity(availQty)
                            .fromLocationCode(locCode)
                            .fromErgonomicTier("GOLDEN_ZONE")
                            .toLocationCode(targetReserveBin)
                            .toErgonomicTier("HIGH_BAY")
                            .priorityScore(68.0)
                            .estimatedTravelSavingsMetersPerDay(6.0)
                            .rationale(String.format(
                                    "Class C slow mover is occupying prime GOLDEN_ZONE bin %s; relocate to %s to free forward pick capacity",
                                    locCode, targetReserveBin))
                            .status("RECOMMENDED")
                            .build());
                }
            }
        }

        double preCompliance = classACount > 0 ? round2(((double) classAInGoldenBefore / classACount) * 100.0) : 100.0;
        double postCompliance = classACount > 0 ? round2(((double) classAInGoldenAfter / classACount) * 100.0) : 100.0;
        double totalMetersSaved = round2(recommendations.stream()
                .mapToDouble(SlottingMoveRecommendation::getEstimatedTravelSavingsMetersPerDay)
                .sum());
        double travelReductionPct = totalMetersSaved > 0.0
                ? round2(Math.min(45.0, (recommendations.size() * 4.5)))
                : 0.0;

        SlottingOptimizationRun run = new SlottingOptimizationRun();
        run.setTenantId(tenantId);
        run.setWarehouseId(warehouseId);
        run.setRunNumber("SLT-" + UUID.randomUUID().toString().substring(0, 8).toUpperCase());
        run.setOptimizationScope(scope);
        run.setTargetZonePrefix(req.getTargetZonePrefix());
        run.setOwnerCustomerCode(req.getOwnerCustomerCode());
        run.setTotalAnalyzedBalances(analyzedCount);
        run.setClassASkusAnalyzed(classACount);
        run.setPreGoldenZoneCompliancePct(preCompliance);
        run.setProjectedGoldenZoneCompliancePct(postCompliance);
        run.setEstimatedDailyTravelReductionMeters(totalMetersSaved);
        run.setEstimatedTravelReductionPct(travelReductionPct);
        run.setTotalRecommendations(recommendations.size());
        run.setExecutedRecommendationsCount(0);
        run.setRecommendations(recommendations);
        run.setTriggeredByOperatorId(req.getOperatorId());
        run.setAnalyzedAt(Instant.now());
        run.setStatus("SIMULATED");
        run.setCustomAttributes(req.getCustomAttributes());

        SlottingOptimizationRun saved = runRepository.save(run);

        outboxPublisher.recordEvent(
                tenantId,
                "SlottingOptimizationRun",
                saved.getId(),
                "SLOTTING_ANALYSIS_COMPLETED",
                PUTAWAY_TOPIC,
                Map.ofEntries(
                        Map.entry("tenantId", tenantId),
                        Map.entry("warehouseId", warehouseId),
                        Map.entry("runNumber", saved.getRunNumber()),
                        Map.entry("totalRecommendations", saved.getTotalRecommendations()),
                        Map.entry("preGoldenZoneCompliancePct", preCompliance),
                        Map.entry("projectedGoldenZoneCompliancePct", postCompliance),
                        Map.entry("estimatedDailyTravelReductionMeters", totalMetersSaved)
                )
        );
        return saved;
    }

    /**
     * Approves and executes recommended re-slotting moves by triggering immediate
     * Zone-to-Zone / Bin-to-Bin stock transfers in Module 27 (wms-inventory-service).
     */
    @Transactional
    public SlottingOptimizationRun executeApprovedRecommendations(String runNumber, ExecuteSlottingMovesRequest req) {
        String tenantId = TenantContext.getTenantId();
        String warehouseId = requireWarehouseId();

        SlottingOptimizationRun run = getRunByNumber(runNumber);
        if ("EXECUTED".equals(run.getStatus()) || "CANCELLED".equals(run.getStatus())) {
            throw new IllegalStateException("Slotting run is already closed with status: " + run.getStatus());
        }

        List<String> targetIds = req.getRecommendationIds();
        Instant now = Instant.now();

        for (SlottingMoveRecommendation rec : run.getRecommendations()) {
            if (!"RECOMMENDED".equals(rec.getStatus())) {
                continue;
            }
            if (targetIds != null && !targetIds.isEmpty()
                    && targetIds.stream().noneMatch(id -> id.equalsIgnoreCase(rec.getRecommendationId()))) {
                continue;
            }

            try {
                String trfNumber = dataClient.executeImmediateStockTransfer(
                        tenantId,
                        warehouseId,
                        req.getSupervisorId(),
                        rec.getSkuCode(),
                        rec.getUom(),
                        rec.getFromLocationCode(),
                        rec.getLpn(),
                        rec.getLotNumber(),
                        rec.getToLocationCode(),
                        rec.getMoveQuantity()
                );
                rec.setTransferOrderNumber(trfNumber);
                rec.setExecutedAt(now);
                rec.setStatus("EXECUTED");
            } catch (Exception ex) {
                log.warn("Failed executing slotting move {} on run {}: {}",
                        rec.getRecommendationId(), runNumber, ex.getMessage());
                rec.setExecutionError(ex.getMessage());
                rec.setStatus("FAILED");
            }
        }

        int executedCount = (int) run.getRecommendations().stream()
                .filter(r -> "EXECUTED".equals(r.getStatus()))
                .count();
        boolean anyRemaining = run.getRecommendations().stream()
                .anyMatch(r -> "RECOMMENDED".equals(r.getStatus()));

        run.setExecutedRecommendationsCount(executedCount);
        run.setApprovedBySupervisorId(req.getSupervisorId());
        run.setLastExecutedAt(now);
        run.setStatus(anyRemaining ? "PARTIALLY_EXECUTED" : "EXECUTED");

        SlottingOptimizationRun saved = runRepository.save(run);

        outboxPublisher.recordEvent(
                tenantId,
                "SlottingOptimizationRun",
                saved.getId(),
                "SLOTTING_OPTIMIZATION_EXECUTED",
                PUTAWAY_TOPIC,
                Map.ofEntries(
                        Map.entry("tenantId", tenantId),
                        Map.entry("warehouseId", warehouseId),
                        Map.entry("runNumber", saved.getRunNumber()),
                        Map.entry("executedRecommendationsCount", executedCount),
                        Map.entry("status", saved.getStatus()),
                        Map.entry("approvedBy", req.getSupervisorId())
                )
        );
        return saved;
    }

    public SlottingOptimizationRun getRunByNumber(String runNumber) {
        String tenantId = TenantContext.getTenantId();
        String warehouseId = requireWarehouseId();
        return runRepository.findByTenantIdAndWarehouseIdAndRunNumber(
                        tenantId, warehouseId, runNumber.trim().toUpperCase())
                .orElseThrow(() -> new IllegalArgumentException("Slotting optimization run not found: " + runNumber));
    }

    public List<SlottingOptimizationRun> listRuns(String status) {
        String tenantId = TenantContext.getTenantId();
        String warehouseId = requireWarehouseId();
        if (status != null && !status.isBlank()) {
            return runRepository.findByTenantIdAndWarehouseIdAndStatus(
                    tenantId, warehouseId, status.trim().toUpperCase());
        }
        return runRepository.findByTenantIdAndWarehouseId(tenantId, warehouseId);
    }

    // --- Ergonomic Scoring Helpers ---

    private String classifyBinErgonomicTier(SnapshotRow loc) {
        String locType = str(loc.get("locationType")).toUpperCase();
        String locCode = str(loc.get("locationCode")).toUpperCase();
        int level = parseInt(loc.get("levelNumber"), inferLevelFromCode(locCode));

        if ("BULK_FLOOR".equals(locType)) {
            return "BULK_FLOOR";
        }
        if ("PICK_FACE".equals(locType) || locCode.contains("PICK")) {
            return (level >= 4) ? "HIGH_BAY" : "GOLDEN_ZONE";
        }
        if (level == 2 || level == 3) {
            return "GOLDEN_ZONE";
        }
        if (level == 1) {
            return "LOWER_REACH";
        }
        return "HIGH_BAY";
    }

    private String inferTierFromCode(String locCode) {
        String upper = locCode.toUpperCase();
        if (upper.contains("PICK")) {
            return "GOLDEN_ZONE";
        }
        int lvl = inferLevelFromCode(upper);
        return (lvl == 2 || lvl == 3) ? "GOLDEN_ZONE" : (lvl == 1 ? "LOWER_REACH" : "HIGH_BAY");
    }

    private int inferLevelFromCode(String locCode) {
        int bIdx = locCode.lastIndexOf("-B");
        if (bIdx > 0 && bIdx + 2 < locCode.length()) {
            try {
                return Integer.parseInt(locCode.substring(bIdx + 2).replaceAll("[^0-9]", ""));
            } catch (NumberFormatException ignored) {
            }
        }
        return 1;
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

    private int parseInt(Object val, int fallback) {
        if (val == null || "null".equalsIgnoreCase(String.valueOf(val))) {
            return fallback;
        }
        try {
            return Integer.parseInt(String.valueOf(val));
        } catch (NumberFormatException ex) {
            return fallback;
        }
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