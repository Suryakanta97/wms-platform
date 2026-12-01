package com.wms.shipping.load.service;

import com.wms.common.outbox.OutboxPublisher;
import com.wms.common.tenant.TenantContext;
import com.wms.shipping.load.dto.AssignStagingToLoadRequest;
import com.wms.shipping.load.dto.AssignVehicleAndDockRequest;
import com.wms.shipping.load.dto.CreateTruckLoadRequest;
import com.wms.shipping.load.model.LoadStopPlan;
import com.wms.shipping.load.model.PlannedLoadUnit;
import com.wms.shipping.load.model.TruckLoad;
import com.wms.shipping.load.repository.TruckLoadRepository;
import com.wms.shipping.staging.model.StagedHandlingUnit;
import com.wms.shipping.staging.model.StagingLaneManifest;
import com.wms.shipping.staging.service.ShipmentStagingService;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

@Service
@RequiredArgsConstructor
public class TruckLoadService {

    private static final String OUTBOUND_SHIPPING_TOPIC = "wms.outbound.shipping";
    private static final List<String> ACTIVE_DOCK_STATUSES =
            List.of("DOCKED_FOR_LOADING", "LOADING_IN_PROGRESS", "LOADED_VERIFIED");

    private final TruckLoadRepository loadRepository;
    private final ShipmentStagingService stagingService;
    private final OutboxPublisher outboxPublisher;

    @Transactional
    public TruckLoad createLoad(CreateTruckLoadRequest req) {
        String tenantId = TenantContext.getTenantId();
        String warehouseId = requireWarehouseId();

        String loadNumber = (req.getLoadNumber() != null && !req.getLoadNumber().isBlank())
                ? req.getLoadNumber().trim()
                : "LOAD-" + UUID.randomUUID().toString().substring(0, 8).toUpperCase();

        loadRepository.findByTenantIdAndWarehouseIdAndLoadNumber(tenantId, warehouseId, loadNumber)
                .ifPresent(existing -> {
                    throw new IllegalArgumentException("Truck load already exists: " + loadNumber);
                });

        if (req.getOutboundDockDoorCode() != null && !req.getOutboundDockDoorCode().isBlank()) {
            ensureOutboundDockAvailable(warehouseId, req.getOutboundDockDoorCode().trim(), null);
        }

        TruckLoad load = new TruckLoad();
        load.setTenantId(tenantId);
        load.setWarehouseId(warehouseId);
        load.setLoadNumber(loadNumber);
        load.setLoadType(req.getLoadType() != null ? req.getLoadType().trim().toUpperCase() : "FTL");
        load.setOwnerCustomerCode(req.getOwnerCustomerCode());
        load.setCarrierCode(req.getCarrierCode());
        load.setTransporterName(req.getTransporterName());
        load.setRouteCode(req.getRouteCode());
        load.setOutboundDockDoorCode(req.getOutboundDockDoorCode() != null ? req.getOutboundDockDoorCode().trim() : null);
        load.setVehicleNumber(req.getVehicleNumber() != null ? req.getVehicleNumber().trim().toUpperCase() : null);
        load.setVehicleType(req.getVehicleType() != null ? req.getVehicleType().trim().toUpperCase() : "32FT_MXL");
        load.setDriverName(req.getDriverName());
        load.setDriverPhone(req.getDriverPhone());
        load.setDriverLicenseNumber(req.getDriverLicenseNumber());
        load.setMaxWeightCapacityKg(req.getMaxWeightCapacityKg() != null ? req.getMaxWeightCapacityKg() : 15000.0);
        load.setMaxVolumeCapacityCbm(req.getMaxVolumeCapacityCbm() != null ? req.getMaxVolumeCapacityCbm() : 45.0);
        load.setMaxPalletCapacity(req.getMaxPalletCapacity() != null ? req.getMaxPalletCapacity() : 20);
        load.setScheduledDepartureAt(req.getScheduledDepartureAt());
        load.setCustomAttributes(req.getCustomAttributes());

        if (load.getVehicleNumber() != null && !load.getVehicleNumber().isBlank()) {
            if (load.getOutboundDockDoorCode() != null && !load.getOutboundDockDoorCode().isBlank()) {
                load.setStatus("DOCKED_FOR_LOADING");
                load.setDockedAt(Instant.now());
            } else {
                load.setStatus("TRUCK_ASSIGNED");
            }
        } else {
            load.setStatus("PLANNED");
        }

        TruckLoad saved = loadRepository.save(load);

        outboxPublisher.recordEvent(
                tenantId,
                "TruckLoad",
                saved.getId(),
                "TRUCK_LOAD_CREATED",
                OUTBOUND_SHIPPING_TOPIC,
                Map.ofEntries(
                        Map.entry("tenantId", tenantId),
                        Map.entry("warehouseId", warehouseId),
                        Map.entry("loadNumber", saved.getLoadNumber()),
                        Map.entry("loadType", saved.getLoadType()),
                        Map.entry("carrierCode", safeStr(saved.getCarrierCode(), "")),
                        Map.entry("routeCode", safeStr(saved.getRouteCode(), "")),
                        Map.entry("status", saved.getStatus())
                )
        );

        if (req.getStagingNumbers() != null && !req.getStagingNumbers().isEmpty()) {
            AssignStagingToLoadRequest assignReq = new AssignStagingToLoadRequest();
            assignReq.setStagingNumbers(req.getStagingNumbers());
            assignReq.setOperatorId(req.getOperatorId());
            return assignStagingManifestsToLoad(saved.getLoadNumber(), assignReq);
        }

        return saved;
    }

    /**
     * Attaches staged shipments from Module 20 onto the TruckLoad:
     * 1. Enforces vehicle weight, volume (CBM), and pallet-spot capacity limits.
     * 2. Computes multi-stop delivery plans and LIFO loading sequences (last drop loaded first).
     * 3. Marks the StagingLaneManifests as ASSIGNED_TO_LOAD.
     */
    @Transactional
    public TruckLoad assignStagingManifestsToLoad(String loadNumber, AssignStagingToLoadRequest req) {
        String tenantId = TenantContext.getTenantId();
        String warehouseId = requireWarehouseId();

        TruckLoad load = getByLoadNumber(loadNumber);
        if ("LOADED_VERIFIED".equals(load.getStatus()) || "DISPATCHED".equals(load.getStatus())
                || "CANCELLED".equals(load.getStatus())) {
            throw new IllegalStateException("Cannot assign staging manifests to load in status: " + load.getStatus());
        }

        Set<String> existingUnitLpns = new LinkedHashSet<>();
        for (PlannedLoadUnit existing : load.getPlannedUnits()) {
            existingUnitLpns.add(existing.getHandlingUnitLpn());
        }

        List<StagingLaneManifest> manifestsToBind = new ArrayList<>();
        List<PlannedLoadUnit> candidateNewUnits = new ArrayList<>();

        Map<String, Integer> stopOverrides = req.getStopSequenceByCustomerOrOrder() != null
                ? req.getStopSequenceByCustomerOrOrder()
                : Map.of();
        Map<String, Double> volumeOverrides = req.getUnitVolumeCbmOverrides() != null
                ? req.getUnitVolumeCbmOverrides()
                : Map.of();

        // Assign default stop numbers sequentially per distinct customer/order if not explicitly supplied
        Map<String, Integer> autoStopMap = new LinkedHashMap<>();
        int nextAutoStop = load.getStops().size() + 1;

        for (String stagingNumber : req.getStagingNumbers()) {
            String trimmedStg = stagingNumber.trim();
            if (load.getStagingNumbers().contains(trimmedStg)) {
                continue;
            }

            StagingLaneManifest manifest = stagingService.getByStagingNumber(trimmedStg);
            if (!"STAGED_READY_FOR_LOAD".equals(manifest.getStatus())
                    && !"STAGING_IN_PROGRESS".equals(manifest.getStatus())) {
                throw new IllegalStateException(String.format(
                        "Staging manifest %s is not ready for load assignment (status: %s)",
                        trimmedStg, manifest.getStatus()
                ));
            }

            if (load.getCarrierCode() == null && manifest.getCarrierCode() != null) {
                load.setCarrierCode(manifest.getCarrierCode());
            }
            if (load.getRouteCode() == null && manifest.getRouteCode() != null) {
                load.setRouteCode(manifest.getRouteCode());
            }
            if (load.getOutboundDockDoorCode() == null && manifest.getDockDoorCode() != null) {
                ensureOutboundDockAvailable(warehouseId, manifest.getDockDoorCode(), load.getId());
                load.setOutboundDockDoorCode(manifest.getDockDoorCode());
            }

            for (StagedHandlingUnit hu : manifest.getHandlingUnits()) {
                if (existingUnitLpns.contains(hu.getHandlingUnitLpn())) {
                    continue;
                }

                String stopKey = (hu.getCustomerCode() != null && !hu.getCustomerCode().isBlank())
                        ? hu.getCustomerCode()
                        : (hu.getOrderNumber() != null ? hu.getOrderNumber() : "STOP_DEFAULT");

                int stopSeq = stopOverrides.getOrDefault(
                        stopKey,
                        stopOverrides.getOrDefault(hu.getOrderNumber(),
                                autoStopMap.computeIfAbsent(stopKey, k -> nextAutoStop + autoStopMap.size()))
                );

                double weightKg = hu.getGrossWeightKg() != null && hu.getGrossWeightKg() > 0.0
                        ? hu.getGrossWeightKg()
                        : 15.0;
                double defaultVol = "PALLET".equalsIgnoreCase(hu.getUnitType()) ? 1.44 : 0.12;
                double volumeCbm = volumeOverrides.getOrDefault(hu.getHandlingUnitLpn(), defaultVol);
                double palletEq = "PALLET".equalsIgnoreCase(hu.getUnitType()) ? 1.0 : 0.25;

                candidateNewUnits.add(PlannedLoadUnit.builder()
                        .stopSequence(stopSeq)
                        .handlingUnitLpn(hu.getHandlingUnitLpn())
                        .unitType(hu.getUnitType() != null ? hu.getUnitType() : "CARTON")
                        .orderNumber(hu.getOrderNumber())
                        .stagingNumber(manifest.getStagingNumber())
                        .stagingLocationCode(manifest.getStagingLocationCode())
                        .customerCode(hu.getCustomerCode())
                        .customerName(hu.getCustomerName())
                        .sscc18Barcode(hu.getSscc18Barcode())
                        .trackingNumber(hu.getTrackingNumber())
                        .sealNumber(hu.getSealNumber())
                        .grossWeightKg(Math.round(weightKg * 1000.0) / 1000.0)
                        .volumeCbm(Math.round(volumeCbm * 1000.0) / 1000.0)
                        .palletEquivalent(palletEq)
                        .loadStatus("PLANNED")
                        .build());

                existingUnitLpns.add(hu.getHandlingUnitLpn());
            }

            manifestsToBind.add(manifest);
        }

        // Enforce Vehicle Capacity Guardrails (Weight, Volume CBM, and Pallet Spots)
        double addedWeight = candidateNewUnits.stream().mapToDouble(PlannedLoadUnit::getGrossWeightKg).sum();
        double addedVolume = candidateNewUnits.stream().mapToDouble(PlannedLoadUnit::getVolumeCbm).sum();
        double addedPallets = candidateNewUnits.stream().mapToDouble(PlannedLoadUnit::getPalletEquivalent).sum();

        double projectedWeight = (load.getPlannedWeightKg() != null ? load.getPlannedWeightKg() : 0.0) + addedWeight;
        double projectedVolume = (load.getPlannedVolumeCbm() != null ? load.getPlannedVolumeCbm() : 0.0) + addedVolume;
        double projectedPallets = (load.getPlannedPalletEquivalents() != null ? load.getPlannedPalletEquivalents() : 0.0) + addedPallets;

        if (projectedWeight > load.getMaxWeightCapacityKg() + 0.01) {
            throw new IllegalStateException(String.format(
                    "Truck weight capacity exceeded on %s: projected %.2f kg > max %.2f kg",
                    loadNumber, projectedWeight, load.getMaxWeightCapacityKg()
            ));
        }
        if (projectedVolume > load.getMaxVolumeCapacityCbm() + 0.01) {
            throw new IllegalStateException(String.format(
                    "Truck volume capacity exceeded on %s: projected %.2f CBM > max %.2f CBM",
                    loadNumber, projectedVolume, load.getMaxVolumeCapacityCbm()
            ));
        }
        if (Math.ceil(projectedPallets) > load.getMaxPalletCapacity()) {
            throw new IllegalStateException(String.format(
                    "Truck pallet floor capacity exceeded on %s: projected %.1f pallets > max %d spots",
                    loadNumber, projectedPallets, load.getMaxPalletCapacity()
            ));
        }

        // Bind staging manifests in Module 20
        Set<String> stagingSet = new LinkedHashSet<>(load.getStagingNumbers());
        Set<String> orderSet = new LinkedHashSet<>(load.getOrderNumbers());
        for (StagingLaneManifest manifest : manifestsToBind) {
            stagingService.assignToTruckLoad(
                    manifest.getStagingNumber(), load.getLoadNumber(), load.getOutboundDockDoorCode());
            stagingSet.add(manifest.getStagingNumber());
            if (manifest.getOrderNumbers() != null) {
                orderSet.addAll(manifest.getOrderNumbers());
            }
        }

        load.getPlannedUnits().addAll(candidateNewUnits);
        load.setStagingNumbers(new ArrayList<>(stagingSet));
        load.setOrderNumbers(new ArrayList<>(orderSet));

        rebuildStopsAndLifoLoadingSequence(load);
        recalculateCapacityMetrics(load);

        TruckLoad saved = loadRepository.save(load);

        outboxPublisher.recordEvent(
                tenantId,
                "TruckLoad",
                saved.getId(),
                "STAGING_ASSIGNED_TO_LOAD",
                OUTBOUND_SHIPPING_TOPIC,
                Map.ofEntries(
                        Map.entry("tenantId", tenantId),
                        Map.entry("warehouseId", warehouseId),
                        Map.entry("loadNumber", saved.getLoadNumber()),
                        Map.entry("stagingNumbers", saved.getStagingNumbers()),
                        Map.entry("orderNumbers", saved.getOrderNumbers()),
                        Map.entry("totalPlannedUnits", saved.getTotalPlannedUnits()),
                        Map.entry("plannedWeightKg", saved.getPlannedWeightKg()),
                        Map.entry("weightUtilizationPct", saved.getWeightUtilizationPct())
                )
        );
        return saved;
    }

    /**
     * Allocates a physical truck, driver, and outbound dock door to the load.
     * Transitions load to DOCKED_FOR_LOADING so Module 22 (Loading Verification) can scan cartons onto the truck.
     */
    @Transactional
    public TruckLoad assignVehicleAndDock(String loadNumber, AssignVehicleAndDockRequest req) {
        String tenantId = TenantContext.getTenantId();
        String warehouseId = requireWarehouseId();

        TruckLoad load = getByLoadNumber(loadNumber);
        if ("DISPATCHED".equals(load.getStatus()) || "CANCELLED".equals(load.getStatus())) {
            throw new IllegalStateException("Cannot assign vehicle/dock to closed load: " + load.getStatus());
        }

        if (req.getOutboundDockDoorCode() != null && !req.getOutboundDockDoorCode().isBlank()) {
            String dock = req.getOutboundDockDoorCode().trim();
            ensureOutboundDockAvailable(warehouseId, dock, load.getId());
            load.setOutboundDockDoorCode(dock);
        }

        load.setVehicleNumber(req.getVehicleNumber().trim().toUpperCase());
        if (req.getVehicleType() != null && !req.getVehicleType().isBlank()) {
            load.setVehicleType(req.getVehicleType().trim().toUpperCase());
        }
        if (req.getCarrierCode() != null && !req.getCarrierCode().isBlank()) {
            load.setCarrierCode(req.getCarrierCode().trim());
        }
        if (req.getTransporterName() != null && !req.getTransporterName().isBlank()) {
            load.setTransporterName(req.getTransporterName().trim());
        }
        load.setDriverName(req.getDriverName().trim());
        load.setDriverPhone(req.getDriverPhone());
        load.setDriverLicenseNumber(req.getDriverLicenseNumber());
        load.setOutboundGateEntryNumber(req.getOutboundGateEntryNumber());

        if (load.getOutboundDockDoorCode() != null && !load.getOutboundDockDoorCode().isBlank()) {
            load.setStatus("DOCKED_FOR_LOADING");
            load.setDockedAt(Instant.now());
        } else {
            load.setStatus("TRUCK_ASSIGNED");
        }

        TruckLoad saved = loadRepository.save(load);

        outboxPublisher.recordEvent(
                tenantId,
                "TruckLoad",
                saved.getId(),
                "TRUCK_DOCKED_FOR_LOADING",
                OUTBOUND_SHIPPING_TOPIC,
                Map.ofEntries(
                        Map.entry("tenantId", tenantId),
                        Map.entry("warehouseId", warehouseId),
                        Map.entry("loadNumber", saved.getLoadNumber()),
                        Map.entry("vehicleNumber", saved.getVehicleNumber()),
                        Map.entry("driverName", saved.getDriverName()),
                        Map.entry("outboundDockDoorCode", safeStr(saved.getOutboundDockDoorCode(), "")),
                        Map.entry("totalPlannedUnits", saved.getTotalPlannedUnits()),
                        Map.entry("status", saved.getStatus())
                )
        );
        return saved;
    }

    /**
     * Allows dispatch supervisors to override the physical loading sequence of handling units on the truck.
     */
    @Transactional
    public TruckLoad resequenceLoadingOrder(String loadNumber, List<String> orderedHandlingUnitLpns) {
        TruckLoad load = getByLoadNumber(loadNumber);
        if ("DISPATCHED".equals(load.getStatus()) || "CANCELLED".equals(load.getStatus())) {
            throw new IllegalStateException("Cannot resequence closed load: " + load.getStatus());
        }

        Map<String, Integer> explicitOrder = new LinkedHashMap<>();
        for (int i = 0; i < orderedHandlingUnitLpns.size(); i++) {
            explicitOrder.put(orderedHandlingUnitLpns.get(i).trim().toUpperCase(), i + 1);
        }

        load.getPlannedUnits().sort(Comparator.comparingInt(u ->
                explicitOrder.getOrDefault(u.getHandlingUnitLpn().toUpperCase(), 9999)));

        for (int i = 0; i < load.getPlannedUnits().size(); i++) {
            load.getPlannedUnits().get(i).setLoadingSequence(i + 1);
        }
        return loadRepository.save(load);
    }

    /**
     * Hook invoked by Module 22 (Loading Verification) when a carton/pallet is scanned onto the truck.
     */
    @Transactional
    public TruckLoad recordUnitLoaded(String loadNumber, String handlingUnitLpn, String operatorId) {
        TruckLoad load = getByLoadNumber(loadNumber);
        PlannedLoadUnit unit = load.getPlannedUnits().stream()
                .filter(u -> u.getHandlingUnitLpn().equalsIgnoreCase(handlingUnitLpn.trim()))
                .findFirst()
                .orElseThrow(() -> new IllegalArgumentException(
                        "Handling unit " + handlingUnitLpn + " is not manifest-assigned to load " + loadNumber));

        unit.setLoadStatus("LOADED_ON_TRUCK");
        unit.setLoadedByOperatorId(operatorId);
        unit.setLoadedAt(Instant.now());

        if (load.getLoadingStartedAt() == null) {
            load.setLoadingStartedAt(Instant.now());
        }
        load.setStatus("LOADING_IN_PROGRESS");
        recalculateCapacityMetrics(load);
        return loadRepository.save(load);
    }

    /**
     * Hook invoked by Module 22 when 100% of planned units are verified on board and trailer is sealed.
     */
    @Transactional
    public TruckLoad markLoadingVerified(String loadNumber, String trailerSealNumber) {
        TruckLoad load = getByLoadNumber(loadNumber);
        load.setTrailerSealNumber(trailerSealNumber);
        load.setLoadingCompletedAt(Instant.now());
        load.setStatus("LOADED_VERIFIED");
        recalculateCapacityMetrics(load);
        return loadRepository.save(load);
    }

    /**
     * Hook invoked by Module 23 (Shipment Release) when the truck is officially released and dispatched.
     */
    @Transactional
    public TruckLoad markDispatched(String loadNumber) {
        TruckLoad load = getByLoadNumber(loadNumber);
        load.setDispatchedAt(Instant.now());
        load.setStatus("DISPATCHED");
        return loadRepository.save(load);
    }

    @Transactional
    public TruckLoad cancelLoad(String loadNumber, String reason) {
        TruckLoad load = getByLoadNumber(loadNumber);
        if ("DISPATCHED".equals(load.getStatus()) || "LOADED_VERIFIED".equals(load.getStatus())) {
            throw new IllegalStateException("Cannot cancel load in status: " + load.getStatus());
        }
        load.setStatus("CANCELLED");
        load.setCancelReason(reason != null && !reason.isBlank() ? reason : "Cancelled by dispatch supervisor");
        return loadRepository.save(load);
    }

    public TruckLoad getByLoadNumber(String loadNumber) {
        String tenantId = TenantContext.getTenantId();
        String warehouseId = requireWarehouseId();
        return loadRepository.findByTenantIdAndWarehouseIdAndLoadNumber(tenantId, warehouseId, loadNumber)
                .orElseThrow(() -> new IllegalArgumentException("Truck load not found: " + loadNumber));
    }

    public List<TruckLoad> listLoads(String status) {
        String tenantId = TenantContext.getTenantId();
        String warehouseId = requireWarehouseId();
        if (status != null && !status.isBlank()) {
            return loadRepository.findByTenantIdAndWarehouseIdAndStatus(tenantId, warehouseId, status.toUpperCase());
        }
        return loadRepository.findByTenantIdAndWarehouseId(tenantId, warehouseId);
    }

    // --- Helpers ---

    /**
     * Builds route stops (1..N) and sorts physical loading sequence in LIFO order:
     * Stop N (last delivery) is loaded first into the front of the truck;
     * within the same stop, heavier pallets are loaded before lighter cartons.
     */
    private void rebuildStopsAndLifoLoadingSequence(TruckLoad load) {
        Map<Integer, LoadStopPlan> stopMap = new LinkedHashMap<>();

        for (PlannedLoadUnit unit : load.getPlannedUnits()) {
            int stopSeq = unit.getStopSequence() != null ? unit.getStopSequence() : 1;
            LoadStopPlan stop = stopMap.computeIfAbsent(stopSeq, s -> LoadStopPlan.builder()
                    .stopSequence(s)
                    .customerCode(unit.getCustomerCode())
                    .customerName(unit.getCustomerName())
                    .orderNumbers(new ArrayList<>())
                    .handlingUnitCount(0)
                    .stopWeightKg(0.0)
                    .stopVolumeCbm(0.0)
                    .build());

            if (unit.getOrderNumber() != null && !stop.getOrderNumbers().contains(unit.getOrderNumber())) {
                stop.getOrderNumbers().add(unit.getOrderNumber());
            }
            stop.setHandlingUnitCount(stop.getHandlingUnitCount() + 1);
            stop.setStopWeightKg(Math.round((stop.getStopWeightKg() + unit.getGrossWeightKg()) * 1000.0) / 1000.0);
            stop.setStopVolumeCbm(Math.round((stop.getStopVolumeCbm() + unit.getVolumeCbm()) * 1000.0) / 1000.0);
        }

        List<LoadStopPlan> sortedStops = new ArrayList<>(stopMap.values());
        sortedStops.sort(Comparator.comparingInt(LoadStopPlan::getStopSequence));
        load.setStops(sortedStops);

        // LIFO loading order: descending stopSequence, then PALLET before CARTON, then heaviest first
        load.getPlannedUnits().sort(Comparator
                .comparingInt((PlannedLoadUnit u) -> u.getStopSequence() != null ? u.getStopSequence() : 1).reversed()
                .thenComparingInt(u -> "PALLET".equalsIgnoreCase(u.getUnitType()) ? 0 : 1)
                .thenComparing(Comparator.comparingDouble(PlannedLoadUnit::getGrossWeightKg).reversed()));

        for (int i = 0; i < load.getPlannedUnits().size(); i++) {
            load.getPlannedUnits().get(i).setLoadingSequence(i + 1);
        }
    }

    private void recalculateCapacityMetrics(TruckLoad load) {
        double weight = load.getPlannedUnits().stream().mapToDouble(PlannedLoadUnit::getGrossWeightKg).sum();
        double volume = load.getPlannedUnits().stream().mapToDouble(PlannedLoadUnit::getVolumeCbm).sum();
        double pallets = load.getPlannedUnits().stream().mapToDouble(PlannedLoadUnit::getPalletEquivalent).sum();
        int loadedCount = (int) load.getPlannedUnits().stream()
                .filter(u -> "LOADED_ON_TRUCK".equals(u.getLoadStatus()))
                .count();

        load.setPlannedWeightKg(Math.round(weight * 1000.0) / 1000.0);
        load.setPlannedVolumeCbm(Math.round(volume * 1000.0) / 1000.0);
        load.setPlannedPalletEquivalents(Math.round(pallets * 100.0) / 100.0);
        load.setTotalPlannedUnits(load.getPlannedUnits().size());
        load.setTotalLoadedUnits(loadedCount);

        double wtPct = load.getMaxWeightCapacityKg() > 0 ? (weight / load.getMaxWeightCapacityKg()) * 100.0 : 0.0;
        double volPct = load.getMaxVolumeCapacityCbm() > 0 ? (volume / load.getMaxVolumeCapacityCbm()) * 100.0 : 0.0;
        double pltPct = load.getMaxPalletCapacity() > 0 ? (pallets / load.getMaxPalletCapacity()) * 100.0 : 0.0;

        load.setWeightUtilizationPct(Math.round(wtPct * 100.0) / 100.0);
        load.setVolumeUtilizationPct(Math.round(volPct * 100.0) / 100.0);
        load.setPalletUtilizationPct(Math.round(pltPct * 100.0) / 100.0);
    }

    private void ensureOutboundDockAvailable(String warehouseId, String dockDoorCode, String excludeLoadId) {
        loadRepository.findFirstByWarehouseIdAndOutboundDockDoorCodeAndStatusIn(
                        warehouseId, dockDoorCode, ACTIVE_DOCK_STATUSES)
                .ifPresent(conflict -> {
                    if (excludeLoadId == null || !excludeLoadId.equals(conflict.getId())) {
                        throw new IllegalStateException(String.format(
                                "Outbound dock door %s in warehouse %s is currently occupied by load %s",
                                dockDoorCode, warehouseId, conflict.getLoadNumber()
                        ));
                    }
                });
    }

    private String safeStr(String val, String fallback) {
        return (val != null && !val.isBlank() && !"null".equalsIgnoreCase(val)) ? val.trim() : fallback;
    }

    private String requireWarehouseId() {
        String wh = TenantContext.getWarehouseId();
        if (wh == null || wh.isBlank()) {
            throw new IllegalArgumentException("X-Warehouse-Id header is required");
        }
        return wh;
    }

    @Transactional
    public TruckLoad recordUnitUnloaded(String loadNumber, String handlingUnitLpn) {
        TruckLoad load = getByLoadNumber(loadNumber);
        if ("LOADED_VERIFIED".equals(load.getStatus()) || "DISPATCHED".equals(load.getStatus())) {
            throw new IllegalStateException("Cannot unload unit from load in status: " + load.getStatus());
        }
        PlannedLoadUnit unit = load.getPlannedUnits().stream()
                .filter(u -> u.getHandlingUnitLpn().equalsIgnoreCase(handlingUnitLpn.trim()))
                .findFirst()
                .orElseThrow(() -> new IllegalArgumentException(
                        "Handling unit " + handlingUnitLpn + " not found on load " + loadNumber));

        unit.setLoadStatus("PLANNED");
        unit.setLoadedByOperatorId(null);
        unit.setLoadedAt(null);
        recalculateCapacityMetrics(load);
        return loadRepository.save(load);
    }
}