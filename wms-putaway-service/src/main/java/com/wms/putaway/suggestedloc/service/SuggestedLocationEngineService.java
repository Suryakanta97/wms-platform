package com.wms.putaway.suggestedloc.service;

import com.wms.common.outbox.OutboxPublisher;
import com.wms.common.tenant.TenantContext;
import com.wms.putaway.slotting.client.SlottingDataClient;
import com.wms.putaway.slotting.client.SlottingDataClient.SnapshotRow;
import com.wms.putaway.slotting.model.SkuVelocityProfile;
import com.wms.putaway.slotting.repository.SkuVelocityProfileRepository;
import com.wms.putaway.suggestedloc.dto.SuggestLocationRequest;
import com.wms.putaway.suggestedloc.dto.SuggestedLocationCandidate;
import com.wms.putaway.suggestedloc.dto.SuggestedLocationResponse;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

@Service
@RequiredArgsConstructor
public class SuggestedLocationEngineService {

    private static final String PUTAWAY_TOPIC = "wms.putaway.tasks";

    private final SlottingDataClient dataClient;
    private final SkuVelocityProfileRepository velocityRepository;
    private final OutboxPublisher outboxPublisher;

    public SuggestedLocationResponse recommendLocation(SuggestLocationRequest req) {
        String tenantId = TenantContext.getTenantId();
        String warehouseId = requireWarehouseId();

        String sku = req.getSkuCode().trim();
        String itemType = req.getItemType().trim().toUpperCase();
        String pkgSize = req.getPackageSizeClass() != null
                ? req.getPackageSizeClass().trim().toUpperCase()
                : "MEDIUM_TOTE";

        double effectiveUnitVol = resolveUnitVolumeCbm(req);
        double totalWeightKg = round3(req.getQuantity() * (req.getUnitWeightKg() != null ? req.getUnitWeightKg() : 1.0));
        double totalVolumeCbm = round4(req.getQuantity() * effectiveUnitVol);

        String abcClass = velocityRepository
                .findByTenantIdAndWarehouseIdAndSkuCode(tenantId, warehouseId, sku)
                .map(SkuVelocityProfile::getAbcVelocityClass)
                .orElse("B");

        Set<String> excluded = new HashSet<>();
        if (req.getExcludeLocationCodes() != null) {
            req.getExcludeLocationCodes().forEach(c -> excluded.add(c.trim().toUpperCase()));
        }

        // Index live inventory balances by locationCode
        List<SnapshotRow> balances = dataClient.fetchInventoryBalances(tenantId, warehouseId);
        Map<String, Double> occupiedQtyByLoc = new HashMap<>();
        Map<String, Set<String>> skusInLoc = new HashMap<>();
        Map<String, Set<String>> lotsInLoc = new HashMap<>();

        for (SnapshotRow bal : balances) {
            double onHand = parseDouble(bal.get("onHandQty"), 0.0);
            if (onHand <= 0.0) {
                continue;
            }
            String loc = str(bal.get("locationCode")).toUpperCase();
            occupiedQtyByLoc.merge(loc, onHand, Double::sum);
            skusInLoc.computeIfAbsent(loc, k -> new HashSet<>()).add(str(bal.get("skuCode")).toUpperCase());
            lotsInLoc.computeIfAbsent(loc, k -> new HashSet<>()).add(str(bal.get("lotNumber")).toUpperCase());
        }

        List<SnapshotRow> allLocations = dataClient.fetchStorageLocations(tenantId, warehouseId);
        List<ScoredLocation> eligible = new ArrayList<>();

        for (SnapshotRow loc : allLocations) {
            String locCode = str(loc.get("locationCode")).toUpperCase();
            if (locCode.isBlank() || excluded.contains(locCode)) {
                continue;
            }

            String status = str(loc.get("status")).toUpperCase();
            if ("BLOCKED".equals(status) || "MAINTENANCE".equals(status) || "INACTIVE".equals(status)) {
                continue;
            }

            String locType = str(loc.get("locationType")).toUpperCase();
            if (!"STORAGE_BIN".equals(locType) && !"PICK_FACE".equals(locType) && !"BULK_FLOOR".equals(locType)) {
                continue;
            }

            boolean isEmpty = occupiedQtyByLoc.getOrDefault(locCode, 0.0) <= 0.0;
            if (req.isRequireEmptyBin() && !isEmpty) {
                continue;
            }

            // 1. Validate Item Type & Environmental / Hazard Compatibility
            if (!isItemTypeCompatibleWithLocation(itemType, loc)) {
                continue;
            }

            // 2. Validate Location Physical Size (Weight & Cubic Volume Capacity)
            double maxWeight = parseDouble(loc.get("maxWeightKg"), 1000.0);
            double currWeight = parseDouble(loc.get("currentWeightKg"), 0.0);
            double remWeight = Math.max(0.0, maxWeight - currWeight);
            if (totalWeightKg > remWeight + 0.001) {
                continue;
            }

            double maxVolume = resolveLocationMaxVolumeCbm(loc);
            double currVolume = parseDouble(loc.get("currentVolumeCbm"), isEmpty ? 0.0 : maxVolume * 0.35);
            double remVolume = Math.max(0.0, maxVolume - currVolume);
            if (totalVolumeCbm > remVolume + 0.0001) {
                continue;
            }

            // 3. Score Candidate Location (0 - 100)
            String zoneCode = str(loc.get("zoneCode")).toUpperCase();
            String ergonomicTier = inferErgonomicTier(locCode, locType, parseInt(loc.get("levelNumber"), 1));
            Set<String> existingSkus = skusInLoc.getOrDefault(locCode, Set.of());
            boolean sameSkuPresent = existingSkus.contains(sku.toUpperCase());

            double score = 0.0;
            List<String> reasons = new ArrayList<>();

            // Factor A: Item-type & zone alignment (+30 pts)
            if (req.getPreferredZoneCode() != null && !req.getPreferredZoneCode().isBlank()
                    && req.getPreferredZoneCode().trim().equalsIgnoreCase(zoneCode)) {
                score += 30.0;
                reasons.add("Matches preferred zone " + zoneCode);
            } else if (matchesSpecializedZone(itemType, zoneCode, locCode)) {
                score += 30.0;
                reasons.add("Dedicated " + itemType + " zone");
            } else {
                score += 20.0;
                reasons.add("Compatible " + itemType + " storage");
            }

            // Factor B: Right-sized bin volume & package size match (+25 pts)
            double postVolPct = maxVolume > 0.0 ? ((currVolume + totalVolumeCbm) / maxVolume) * 100.0 : 50.0;
            double postWtPct = maxWeight > 0.0 ? ((currWeight + totalWeightKg) / maxWeight) * 100.0 : 50.0;
            if (matchesPackageSize(pkgSize, locType, maxVolume)) {
                score += 15.0;
                reasons.add("Sized for " + pkgSize);
            } else {
                score += 7.0;
            }
            // Optimal bin fill target is 30% - 85% (avoids wasting large pallet bays on tiny items)
            if (postVolPct >= 25.0 && postVolPct <= 85.0) {
                score += 10.0;
                reasons.add(String.format("Optimal %.0f%% space fit", postVolPct));
            } else {
                score += 5.0;
            }

            // Factor C: Consolidation vs. Clean Bin (+20 pts)
            if (req.isPreferSameSkuConsolidation() && sameSkuPresent) {
                score += 20.0;
                reasons.add("Co-locates with existing " + sku + " stock");
            } else if (isEmpty) {
                score += 16.0;
                reasons.add("Clean empty location");
            } else if (existingSkus.size() == 1) {
                score += 8.0;
            }

            // Factor D: ABC Velocity Ergonomic Alignment (+15 pts)
            if (("A".equals(abcClass) && "GOLDEN_ZONE".equals(ergonomicTier))
                    || ("B".equals(abcClass) && "LOWER_REACH".equals(ergonomicTier))
                    || ("C".equals(abcClass) && ("HIGH_BAY".equals(ergonomicTier) || "BULK_FLOOR".equals(ergonomicTier)))) {
                score += 15.0;
                reasons.add("Class " + abcClass + " aligned with " + ergonomicTier);
            } else {
                score += 6.0;
            }

            // Factor E: Weight headroom (+10 pts)
            score += Math.max(0.0, Math.min(10.0, (100.0 - postWtPct) / 10.0));

            eligible.add(new ScoredLocation(
                    locCode,
                    zoneCode,
                    str(loc.get("aisleCode")),
                    str(loc.get("rackCode")),
                    parseInt(loc.get("levelNumber"), 1),
                    locType,
                    ergonomicTier,
                    round2(score),
                    round2(remWeight),
                    round4(remVolume),
                    round1(postWtPct),
                    round1(postVolPct),
                    sameSkuPresent,
                    String.join("; ", reasons)
            ));
        }

        if (eligible.isEmpty()) {
            throw new IllegalStateException(String.format(
                    "No compatible storage location found in %s for SKU %s (itemType=%s, weight=%.2f kg, volume=%.4f cbm)",
                    warehouseId, sku, itemType, totalWeightKg, totalVolumeCbm
            ));
        }

        eligible.sort(Comparator.comparingDouble(ScoredLocation::score).reversed()
                .thenComparing(ScoredLocation::locationCode));

        int limit = (req.getMaxCandidates() != null && req.getMaxCandidates() > 0) ? req.getMaxCandidates() : 5;
        List<SuggestedLocationCandidate> candidates = new ArrayList<>();
        for (int i = 0; i < Math.min(limit, eligible.size()); i++) {
            ScoredLocation sl = eligible.get(i);
            candidates.add(SuggestedLocationCandidate.builder()
                    .rank(i + 1)
                    .locationCode(sl.locationCode())
                    .zoneCode(sl.zoneCode())
                    .aisleCode(sl.aisleCode())
                    .rackCode(sl.rackCode())
                    .levelNumber(sl.levelNumber())
                    .locationType(sl.locationType())
                    .ergonomicTier(sl.ergonomicTier())
                    .matchScore(sl.score())
                    .remainingWeightCapacityKg(sl.remWeight())
                    .remainingVolumeCapacityCbm(sl.remVolume())
                    .projectedWeightUtilizationPct(sl.postWtPct())
                    .projectedVolumeUtilizationPct(sl.postVolPct())
                    .hasExistingSameSkuStock(sl.sameSkuPresent())
                    .selectionReason(sl.reason())
                    .build());
        }

        SuggestedLocationCandidate primary = candidates.getFirst();
        List<SuggestedLocationCandidate> alternatives = candidates.size() > 1
                ? candidates.subList(1, candidates.size())
                : List.of();

        String suggestionId = "LOC-SUG-" + UUID.randomUUID().toString().substring(0, 8).toUpperCase();

        outboxPublisher.recordEvent(
                tenantId,
                "SuggestedLocation",
                suggestionId,
                "PUTAWAY_LOCATION_SUGGESTED",
                PUTAWAY_TOPIC,
                Map.ofEntries(
                        Map.entry("tenantId", tenantId),
                        Map.entry("warehouseId", warehouseId),
                        Map.entry("suggestionId", suggestionId),
                        Map.entry("skuCode", sku),
                        Map.entry("itemType", itemType),
                        Map.entry("recommendedLocationCode", primary.getLocationCode()),
                        Map.entry("matchScore", primary.getMatchScore())
                )
        );

        return SuggestedLocationResponse.builder()
                .suggestionId(suggestionId)
                .skuCode(sku)
                .itemType(itemType)
                .requestedQuantity(req.getQuantity())
                .totalIncomingWeightKg(totalWeightKg)
                .totalIncomingVolumeCbm(totalVolumeCbm)
                .skuVelocityClass(abcClass)
                .primaryRecommendedLocation(primary)
                .alternativeLocations(alternatives)
                .evaluatedAt(Instant.now())
                .build();
    }

    // --- Item Type & Location Size Matching Rules ---

    private boolean isItemTypeCompatibleWithLocation(String itemType, SnapshotRow loc) {
        String zone = str(loc.get("zoneCode")).toUpperCase();
        String code = str(loc.get("locationCode")).toUpperCase();
        String allowedType = str(loc.get("allowedItemType")).toUpperCase();
        String tempZone = str(loc.get("temperatureControlled")).toUpperCase();

        if (!allowedType.isBlank() && !"ALL".equals(allowedType) && !"ANY".equals(allowedType)) {
            return allowedType.contains(itemType);
        }

        boolean isColdBin = zone.contains("COLD") || zone.contains("CHILL") || code.contains("COLD") || "TRUE".equals(tempZone);
        boolean isHazmatBin = zone.contains("HAZ") || code.contains("HAZ");
        boolean isHighValueBin = zone.contains("VAULT") || zone.contains("SECURE") || code.contains("VAULT");

        return switch (itemType) {
            case "COLD_CHAIN" -> isColdBin;
            case "HAZMAT" -> isHazmatBin;
            case "HIGH_VALUE" -> isHighValueBin || (!isColdBin && !isHazmatBin);
            case "BULK", "TEXTILE_ROLL" -> !isColdBin && !isHazmatBin;
            default -> !isColdBin && !isHazmatBin; // AMBIENT / FRAGILE / STANDARD avoid specialized cold/hazmat cages
        };
    }

    private boolean matchesSpecializedZone(String itemType, String zoneCode, String locCode) {
        if ("COLD_CHAIN".equals(itemType)) return zoneCode.contains("COLD") || locCode.contains("COLD");
        if ("HAZMAT".equals(itemType)) return zoneCode.contains("HAZ") || locCode.contains("HAZ");
        if ("BULK".equals(itemType) || "TEXTILE_ROLL".equals(itemType)) return zoneCode.contains("BULK") || locCode.contains("BULK");
        if ("FRAGILE".equals(itemType)) return zoneCode.contains("PICK") || locCode.contains("PICK");
        return false;
    }

    private boolean matchesPackageSize(String pkgSize, String locType, double maxVolumeCbm) {
        return switch (pkgSize) {
            case "SMALL_BIN" -> "PICK_FACE".equals(locType) || maxVolumeCbm <= 0.5;
            case "MEDIUM_TOTE" -> "PICK_FACE".equals(locType) || "STORAGE_BIN".equals(locType);
            case "LARGE_CARTON" -> "STORAGE_BIN".equals(locType) || "BULK_FLOOR".equals(locType);
            case "PALLET_LOAD" -> "BULK_FLOOR".equals(locType) || maxVolumeCbm >= 1.2;
            default -> true;
        };
    }

    private double resolveUnitVolumeCbm(SuggestLocationRequest req) {
        if (req.getLengthCm() != null && req.getWidthCm() != null && req.getHeightCm() != null
                && req.getLengthCm() > 0 && req.getWidthCm() > 0 && req.getHeightCm() > 0) {
            return (req.getLengthCm() * req.getWidthCm() * req.getHeightCm()) / 1_000_000.0;
        }
        return (req.getUnitVolumeCbm() != null && req.getUnitVolumeCbm() > 0.0) ? req.getUnitVolumeCbm() : 0.01;
    }

    private double resolveLocationMaxVolumeCbm(SnapshotRow loc) {
        double explicit = parseDouble(loc.get("maxVolumeCbm"), 0.0);
        if (explicit > 0.0) {
            return explicit;
        }
        double l = parseDouble(loc.get("lengthCm"), 0.0);
        double w = parseDouble(loc.get("widthCm"), 0.0);
        double h = parseDouble(loc.get("heightCm"), 0.0);
        if (l > 0.0 && w > 0.0 && h > 0.0) {
            return (l * w * h) / 1_000_000.0;
        }
        String locType = str(loc.get("locationType")).toUpperCase();
        return "BULK_FLOOR".equals(locType) ? 4.0 : ("PICK_FACE".equals(locType) ? 0.6 : 1.5);
    }

    private String inferErgonomicTier(String locCode, String locType, int level) {
        if ("BULK_FLOOR".equals(locType)) return "BULK_FLOOR";
        if ("PICK_FACE".equals(locType) || locCode.contains("PICK")) return level >= 4 ? "HIGH_BAY" : "GOLDEN_ZONE";
        if (level == 2 || level == 3) return "GOLDEN_ZONE";
        if (level == 1) return "LOWER_REACH";
        return "HIGH_BAY";
    }

    private record ScoredLocation(
            String locationCode, String zoneCode, String aisleCode, String rackCode,
            int levelNumber, String locationType, String ergonomicTier,
            double score, double remWeight, double remVolume,
            double postWtPct, double postVolPct, boolean sameSkuPresent, String reason
    ) {}

    private String str(Object val) {
        return (val != null && !"null".equalsIgnoreCase(String.valueOf(val))) ? String.valueOf(val).trim() : "";
    }

    private double parseDouble(Object val, double fallback) {
        if (val == null || "null".equalsIgnoreCase(String.valueOf(val))) return fallback;
        try { return Double.parseDouble(String.valueOf(val)); } catch (NumberFormatException ex) { return fallback; }
    }

    private int parseInt(Object val, int fallback) {
        if (val == null || "null".equalsIgnoreCase(String.valueOf(val))) return fallback;
        try { return Integer.parseInt(String.valueOf(val)); } catch (NumberFormatException ex) { return fallback; }
    }

    private double round1(double v) { return Math.round(v * 10.0) / 10.0; }
    private double round2(double v) { return Math.round(v * 100.0) / 100.0; }
    private double round3(double v) { return Math.round(v * 1000.0) / 1000.0; }
    private double round4(double v) { return Math.round(v * 10000.0) / 10000.0; }

    private String requireWarehouseId() {
        String wh = TenantContext.getWarehouseId();
        if (wh == null || wh.isBlank()) throw new IllegalArgumentException("X-Warehouse-Id header is required");
        return wh;
    }

    public record ResolvedPutawayTarget(
            String targetLocationCode,
            String suggestionId,
            String ergonomicTier,
            Double matchScore,
            String selectionReason,
            boolean usedFallback
    ) {}

    /**
     * Enriches an incoming PUTAWAY_ELIGIBLE event with catalog SKU dimensions/itemType,
     * runs SuggestedLocationEngineService, and falls back safely if no bin rules match yet.
     */
    public ResolvedPutawayTarget resolveForPutawayEvent(
            String skuCode,
            double quantity,
            String uom,
            String lotNumber,
            String explicitItemType,
            Double explicitUnitWeightKg,
            Double explicitUnitVolumeCbm,
            String preferredZoneCode,
            String fallbackLocationCode) {

        String tenantId = TenantContext.getTenantId();
        String warehouseId = requireWarehouseId();

        SnapshotRow skuMeta = dataClient.fetchSkuMetadata(tenantId, warehouseId, skuCode);

        String resolvedItemType = firstNonBlank(
                explicitItemType,
                str(skuMeta.get("itemType")),
                str(skuMeta.get("storageCondition")),
                str(skuMeta.get("handlingCategory")),
                "AMBIENT"
        ).toUpperCase();

        String resolvedPkgSize = firstNonBlank(
                str(skuMeta.get("packageSizeClass")),
                "PALLET".equalsIgnoreCase(uom) ? "PALLET_LOAD" : ("CASE".equalsIgnoreCase(uom) ? "LARGE_CARTON" : "MEDIUM_TOTE")
        ).toUpperCase();

        double unitWeight = (explicitUnitWeightKg != null && explicitUnitWeightKg > 0.0)
                ? explicitUnitWeightKg
                : parseDouble(skuMeta.get("unitWeightKg"), parseDouble(skuMeta.get("grossWeightKg"), 1.0));

        double unitVolume = (explicitUnitVolumeCbm != null && explicitUnitVolumeCbm > 0.0)
                ? explicitUnitVolumeCbm
                : parseDouble(skuMeta.get("unitVolumeCbm"), 0.01);

        SuggestLocationRequest req = new SuggestLocationRequest();
        req.setSkuCode(skuCode);
        req.setSkuDescription(str(skuMeta.get("description")));
        req.setItemType(resolvedItemType);
        req.setPackageSizeClass(resolvedPkgSize);
        req.setQuantity(Math.max(0.001, quantity));
        req.setUom(uom != null && !uom.isBlank() ? uom : "EACH");
        req.setUnitWeightKg(unitWeight);
        req.setUnitVolumeCbm(unitVolume);
        req.setLengthCm(parseDouble(skuMeta.get("lengthCm"), 0.0) > 0 ? parseDouble(skuMeta.get("lengthCm"), 0.0) : null);
        req.setWidthCm(parseDouble(skuMeta.get("widthCm"), 0.0) > 0 ? parseDouble(skuMeta.get("widthCm"), 0.0) : null);
        req.setHeightCm(parseDouble(skuMeta.get("heightCm"), 0.0) > 0 ? parseDouble(skuMeta.get("heightCm"), 0.0) : null);
        req.setLotNumber(lotNumber);
        req.setPreferredZoneCode(preferredZoneCode);
        req.setPreferSameSkuConsolidation(true);

        try {
            SuggestedLocationResponse suggestion = recommendLocation(req);
            SuggestedLocationCandidate best = suggestion.getPrimaryRecommendedLocation();
            return new ResolvedPutawayTarget(
                    best.getLocationCode(),
                    suggestion.getSuggestionId(),
                    best.getErgonomicTier(),
                    best.getMatchScore(),
                    best.getSelectionReason(),
                    false
            );
        } catch (Exception ex) {
            String safeFallback = (fallbackLocationCode != null && !fallbackLocationCode.isBlank())
                    ? fallbackLocationCode.trim().toUpperCase()
                    : "Z-RES-A01-B1";
            return new ResolvedPutawayTarget(
                    safeFallback,
                    "FALLBACK-DEFAULT",
                    "HIGH_BAY",
                    0.0,
                    "Fallback target location assigned (" + ex.getMessage() + ")",
                    true
            );
        }
    }

    private String firstNonBlank(String... values) {
        for (String v : values) {
            if (v != null && !v.isBlank() && !"null".equalsIgnoreCase(v)) {
                return v.trim();
            }
        }
        return "";
    }
}