package com.wms.shipping.staging.service;

import com.wms.common.outbox.OutboxPublisher;
import com.wms.common.tenant.TenantContext;
import com.wms.shipping.label.model.ShippingLabel;
import com.wms.shipping.label.repository.ShippingLabelRepository;
import com.wms.shipping.staging.dto.ConsolidatePalletInStageRequest;
import com.wms.shipping.staging.dto.CreateStagingManifestRequest;
import com.wms.shipping.staging.dto.CreateStagingManifestRequest.ExpectedUnitInput;
import com.wms.shipping.staging.dto.ScanStageUnitRequest;
import com.wms.shipping.staging.model.StagedHandlingUnit;
import com.wms.shipping.staging.model.StagingLaneManifest;
import com.wms.shipping.staging.repository.StagingLaneManifestRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

@Service
@RequiredArgsConstructor
public class ShipmentStagingService {

    private static final String OUTBOUND_SHIPPING_TOPIC = "wms.outbound.shipping";
    private static final List<String> OPEN_STAGING_STATUSES =
            List.of("EXPECTED", "STAGING_IN_PROGRESS", "STAGED_READY_FOR_LOAD");

    private final StagingLaneManifestRepository stagingRepository;
    private final ShippingLabelRepository labelRepository;
    private final OutboxPublisher outboxPublisher;

    /**
     * Creates or appends expected cartons/pallets into an active StagingLaneManifest
     * grouped by DOCK, ROUTE, CUSTOMER, or ORDER.
     */
    @Transactional
    public StagingLaneManifest createOrAppendStagingManifest(CreateStagingManifestRequest req) {
        String tenantId = TenantContext.getTenantId();
        String warehouseId = requireWarehouseId();

        String stagingLoc = req.getStagingLocationCode().trim();
        String stagingMode = (req.getStagingMode() != null && !req.getStagingMode().isBlank())
                ? req.getStagingMode().trim().toUpperCase()
                : "BY_DOCK";

        // Reuse an open staging manifest in the same staging lane if it matches route/customer grouping
        Optional<StagingLaneManifest> existingOpen = stagingRepository
                .findFirstByTenantIdAndWarehouseIdAndStagingLocationCodeAndStatusInOrderByCreatedAtDesc(
                        tenantId, warehouseId, stagingLoc, List.of("EXPECTED", "STAGING_IN_PROGRESS"));

        StagingLaneManifest manifest;
        boolean isNew = false;

        if (existingOpen.isPresent() && isCompatibleGrouping(existingOpen.get(), req, stagingMode)) {
            manifest = existingOpen.get();
        } else {
            isNew = true;
            String stagingNo = (req.getStagingNumber() != null && !req.getStagingNumber().isBlank())
                    ? req.getStagingNumber().trim()
                    : "STG-" + UUID.randomUUID().toString().substring(0, 8).toUpperCase();

            stagingRepository.findByTenantIdAndWarehouseIdAndStagingNumber(tenantId, warehouseId, stagingNo)
                    .ifPresent(dup -> {
                        throw new IllegalArgumentException("Staging manifest already exists: " + stagingNo);
                    });

            manifest = new StagingLaneManifest();
            manifest.setTenantId(tenantId);
            manifest.setWarehouseId(warehouseId);
            manifest.setStagingNumber(stagingNo);
            manifest.setStagingMode(stagingMode);
            manifest.setStagingLocationCode(stagingLoc);
            manifest.setDockDoorCode(req.getDockDoorCode());
            manifest.setCarrierCode(req.getCarrierCode());
            manifest.setRouteCode(req.getRouteCode());
            manifest.setCustomerCode(req.getCustomerCode());
            manifest.setCustomerName(req.getCustomerName());
            manifest.setOwnerCustomerCode(req.getOwnerCustomerCode());
            manifest.setStatus("EXPECTED");
            manifest.setCustomAttributes(req.getCustomAttributes());
        }

        Set<String> orderSet = new LinkedHashSet<>(manifest.getOrderNumbers());
        Set<String> waveSet = new LinkedHashSet<>(manifest.getWaveNumbers());
        if (req.getOrderNumbers() != null) {
            orderSet.addAll(req.getOrderNumbers());
        }

        if (req.getExpectedUnits() != null) {
            for (ExpectedUnitInput input : req.getExpectedUnits()) {
                String lpn = input.getHandlingUnitLpn().trim();
                boolean alreadyListed = manifest.getHandlingUnits().stream()
                        .anyMatch(u -> u.getHandlingUnitLpn().equalsIgnoreCase(lpn));
                if (alreadyListed) {
                    continue;
                }

                // Enrich with SSCC-18, trackingNumber, and sealNumber from Module 19 ShippingLabel if generated
                Optional<ShippingLabel> labelOpt = labelRepository
                        .findByTenantIdAndWarehouseIdAndTargetLpn(tenantId, warehouseId, lpn)
                        .stream()
                        .filter(l -> !"VOIDED".equals(l.getStatus()))
                        .findFirst();

                String sscc = firstNonBlank(input.getSscc18Barcode(), labelOpt.map(ShippingLabel::getSscc18Barcode).orElse(null));
                String tracking = firstNonBlank(input.getTrackingNumber(), labelOpt.map(ShippingLabel::getTrackingNumber).orElse(null));
                String seal = firstNonBlank(input.getSealNumber(), labelOpt.map(ShippingLabel::getSealNumber).orElse(null));
                Double weight = input.getGrossWeightKg() != null
                        ? input.getGrossWeightKg()
                        : labelOpt.map(ShippingLabel::getGrossWeightKg).orElse(0.0);

                if (input.getOrderNumber() != null && !input.getOrderNumber().isBlank()) {
                    orderSet.add(input.getOrderNumber());
                }
                if (input.getWaveNumber() != null && !input.getWaveNumber().isBlank()) {
                    waveSet.add(input.getWaveNumber());
                }
                if (manifest.getCarrierCode() == null && labelOpt.isPresent()) {
                    manifest.setCarrierCode(labelOpt.get().getCarrierCode());
                }
                if (manifest.getRouteCode() == null && labelOpt.isPresent()) {
                    manifest.setRouteCode(labelOpt.get().getRouteCode());
                }

                manifest.getHandlingUnits().add(StagedHandlingUnit.builder()
                        .handlingUnitLpn(lpn)
                        .unitType(input.getUnitType() != null ? input.getUnitType().toUpperCase() : "CARTON")
                        .orderNumber(input.getOrderNumber())
                        .waveNumber(input.getWaveNumber())
                        .customerCode(firstNonBlank(input.getCustomerCode(), manifest.getCustomerCode()))
                        .customerName(firstNonBlank(input.getCustomerName(), manifest.getCustomerName()))
                        .sscc18Barcode(sscc)
                        .trackingNumber(tracking)
                        .sealNumber(seal)
                        .grossWeightKg(weight)
                        .unitStatus("EXPECTED")
                        .build());
            }
        }

        manifest.setOrderNumbers(new ArrayList<>(orderSet));
        manifest.setWaveNumbers(new ArrayList<>(waveSet));
        recalculateTotals(manifest);

        StagingLaneManifest saved = stagingRepository.save(manifest);

        if (isNew) {
            outboxPublisher.recordEvent(
                    tenantId,
                    "StagingLaneManifest",
                    saved.getId(),
                    "STAGING_CREATED",
                    OUTBOUND_SHIPPING_TOPIC,
                    Map.ofEntries(
                            Map.entry("tenantId", tenantId),
                            Map.entry("warehouseId", warehouseId),
                            Map.entry("stagingNumber", saved.getStagingNumber()),
                            Map.entry("stagingMode", saved.getStagingMode()),
                            Map.entry("stagingLocationCode", saved.getStagingLocationCode()),
                            Map.entry("dockDoorCode", safeStr(saved.getDockDoorCode(), "")),
                            Map.entry("carrierCode", safeStr(saved.getCarrierCode(), "")),
                            Map.entry("routeCode", safeStr(saved.getRouteCode(), "")),
                            Map.entry("totalExpectedUnits", saved.getTotalExpectedUnits())
                    )
            );
        }
        return saved;
    }

    /**
     * RF Handheld scan confirmation:
     * Operator scans the physical staging lane barcode and the Carton/Pallet LPN placed in that lane.
     * Automatically transitions manifest to STAGED_READY_FOR_LOAD once 100% of expected units are staged.
     */
    @Transactional
    public StagingLaneManifest scanUnitIntoStage(String stagingNumber, ScanStageUnitRequest req) {
        String tenantId = TenantContext.getTenantId();
        String warehouseId = requireWarehouseId();

        StagingLaneManifest manifest = getByStagingNumber(stagingNumber);
        if ("ASSIGNED_TO_LOAD".equals(manifest.getStatus()) || "CANCELLED".equals(manifest.getStatus())) {
            throw new IllegalStateException("Staging manifest is closed with status: " + manifest.getStatus());
        }

        String scannedLane = req.getScannedStagingLocationCode().trim();
        if (!manifest.getStagingLocationCode().equalsIgnoreCase(scannedLane)) {
            throw new IllegalArgumentException(String.format(
                    "Staging lane mismatch: manifest expects %s but operator scanned %s",
                    manifest.getStagingLocationCode(), scannedLane
            ));
        }

        String scannedLpn = req.getScannedHandlingUnitLpn().trim();
        StagedHandlingUnit unit = manifest.getHandlingUnits().stream()
                .filter(u -> u.getHandlingUnitLpn().equalsIgnoreCase(scannedLpn))
                .findFirst()
                .orElseThrow(() -> new IllegalArgumentException(String.format(
                        "Handling unit %s does not belong to staging manifest %s (wrong route/dock/customer lane)",
                        scannedLpn, stagingNumber
                )));

        if ("STAGED".equals(unit.getUnitStatus()) || "ASSIGNED_TO_LOAD".equals(unit.getUnitStatus())) {
            throw new IllegalStateException("Handling unit " + scannedLpn + " is already " + unit.getUnitStatus());
        }

        Instant now = Instant.now();
        unit.setUnitStatus("STAGED");
        unit.setStagedByOperatorId(req.getOperatorId());
        unit.setStagedAt(now);
        if (req.getGrossWeightKg() != null && req.getGrossWeightKg() > 0.0) {
            unit.setGrossWeightKg(req.getGrossWeightKg());
        }

        if (manifest.getFirstStagedAt() == null) {
            manifest.setFirstStagedAt(now);
        }

        boolean wasAlreadyReady = "STAGED_READY_FOR_LOAD".equals(manifest.getStatus());
        recalculateTotals(manifest);

        boolean allUnitsStaged = !manifest.getHandlingUnits().isEmpty()
                && manifest.getHandlingUnits().stream().allMatch(u -> "STAGED".equals(u.getUnitStatus()));

        if (allUnitsStaged) {
            manifest.setStatus("STAGED_READY_FOR_LOAD");
            manifest.setReadyForLoadAt(now);
        } else {
            manifest.setStatus("STAGING_IN_PROGRESS");
        }

        StagingLaneManifest saved = stagingRepository.save(manifest);

        outboxPublisher.recordEvent(
                tenantId,
                "StagingLaneManifest",
                saved.getId() + ":" + scannedLpn,
                "HANDLING_UNIT_STAGED",
                OUTBOUND_SHIPPING_TOPIC,
                Map.ofEntries(
                        Map.entry("tenantId", tenantId),
                        Map.entry("warehouseId", warehouseId),
                        Map.entry("stagingNumber", saved.getStagingNumber()),
                        Map.entry("stagingLocationCode", saved.getStagingLocationCode()),
                        Map.entry("handlingUnitLpn", scannedLpn),
                        Map.entry("orderNumber", safeStr(unit.getOrderNumber(), "")),
                        Map.entry("stagedBy", req.getOperatorId())
                )
        );

        if (!wasAlreadyReady && "STAGED_READY_FOR_LOAD".equals(saved.getStatus())) {
            List<String> stagedLpns = saved.getHandlingUnits().stream()
                    .map(StagedHandlingUnit::getHandlingUnitLpn)
                    .toList();

            outboxPublisher.recordEvent(
                    tenantId,
                    "StagingLaneManifest",
                    saved.getId(),
                    "SHIPMENT_STAGED_READY_FOR_LOAD",
                    OUTBOUND_SHIPPING_TOPIC,
                    Map.ofEntries(
                            Map.entry("tenantId", tenantId),
                            Map.entry("warehouseId", warehouseId),
                            Map.entry("stagingNumber", saved.getStagingNumber()),
                            Map.entry("stagingLocationCode", saved.getStagingLocationCode()),
                            Map.entry("dockDoorCode", safeStr(saved.getDockDoorCode(), "")),
                            Map.entry("carrierCode", safeStr(saved.getCarrierCode(), "")),
                            Map.entry("routeCode", safeStr(saved.getRouteCode(), "")),
                            Map.entry("customerCode", safeStr(saved.getCustomerCode(), "")),
                            Map.entry("orderNumbers", saved.getOrderNumbers()),
                            Map.entry("stagedHandlingUnitLpns", stagedLpns),
                            Map.entry("totalStagedUnits", saved.getTotalStagedUnits()),
                            Map.entry("totalStagedWeightKg", saved.getTotalStagedWeightKg())
                    )
            );
        }

        return saved;
    }

    /**
     * Consolidates multiple STAGED cartons inside a staging lane onto a single Master Pallet (PLT-...)
     * for forklift/dock loading in Modules 21 & 22.
     */
    @Transactional
    public StagingLaneManifest consolidateCartonsOntoPallet(
            String stagingNumber, ConsolidatePalletInStageRequest req) {

        StagingLaneManifest manifest = getByStagingNumber(stagingNumber);
        if ("ASSIGNED_TO_LOAD".equals(manifest.getStatus()) || "CANCELLED".equals(manifest.getStatus())) {
            throw new IllegalStateException("Cannot palletize closed staging manifest: " + manifest.getStatus());
        }

        List<StagedHandlingUnit> matchedCartons = new ArrayList<>();
        for (String cartonLpn : req.getCartonLpnsToConsolidate()) {
            StagedHandlingUnit unit = manifest.getHandlingUnits().stream()
                    .filter(u -> u.getHandlingUnitLpn().equalsIgnoreCase(cartonLpn.trim()))
                    .findFirst()
                    .orElseThrow(() -> new IllegalArgumentException(
                            "Carton LPN " + cartonLpn + " not found in staging manifest " + stagingNumber));
            if (!"STAGED".equals(unit.getUnitStatus())) {
                throw new IllegalStateException(
                        "Carton " + cartonLpn + " must be physically STAGED before palletizing. Current: " + unit.getUnitStatus());
            }
            matchedCartons.add(unit);
        }

        double cartonsWeight = matchedCartons.stream()
                .mapToDouble(c -> c.getGrossWeightKg() != null ? c.getGrossWeightKg() : 0.0)
                .sum();
        double palletTare = req.getPalletTareWeightKg() != null ? req.getPalletTareWeightKg() : 15.0;

        List<String> childLpns = matchedCartons.stream()
                .map(StagedHandlingUnit::getHandlingUnitLpn)
                .toList();

        manifest.getHandlingUnits().removeAll(matchedCartons);

        StagedHandlingUnit masterPallet = StagedHandlingUnit.builder()
                .handlingUnitLpn(req.getMasterPalletLpn().trim())
                .unitType("PALLET")
                .orderNumber(matchedCartons.size() == 1 ? matchedCartons.getFirst().getOrderNumber() : "CONSOLIDATED_PALLET")
                .waveNumber(matchedCartons.getFirst().getWaveNumber())
                .customerCode(matchedCartons.getFirst().getCustomerCode())
                .customerName(matchedCartons.getFirst().getCustomerName())
                .grossWeightKg(Math.round((cartonsWeight + palletTare) * 1000.0) / 1000.0)
                .childCartonLpns(childLpns)
                .unitStatus("STAGED")
                .stagedByOperatorId(req.getOperatorId())
                .stagedAt(Instant.now())
                .build();

        manifest.getHandlingUnits().add(masterPallet);
        recalculateTotals(manifest);
        return stagingRepository.save(manifest);
    }

    /**
     * Hook invoked by Module 21 (Truck / Load Management) when a staged shipment is assigned to a truck load.
     */
    @Transactional
    public StagingLaneManifest assignToTruckLoad(String stagingNumber, String loadNumber, String dockDoorCode) {
        StagingLaneManifest manifest = getByStagingNumber(stagingNumber);
        if (!"STAGED_READY_FOR_LOAD".equals(manifest.getStatus()) && !"STAGING_IN_PROGRESS".equals(manifest.getStatus())) {
            throw new IllegalStateException("Staging manifest is not ready for load assignment: " + manifest.getStatus());
        }
        manifest.setLoadNumber(loadNumber);
        if (dockDoorCode != null && !dockDoorCode.isBlank()) {
            manifest.setDockDoorCode(dockDoorCode);
        }
        manifest.getHandlingUnits().forEach(u -> u.setUnitStatus("ASSIGNED_TO_LOAD"));
        manifest.setStatus("ASSIGNED_TO_LOAD");
        return stagingRepository.save(manifest);
    }

    @Transactional
    public StagingLaneManifest cancelStaging(String stagingNumber, String reason) {
        StagingLaneManifest manifest = getByStagingNumber(stagingNumber);
        if ("ASSIGNED_TO_LOAD".equals(manifest.getStatus())) {
            throw new IllegalStateException("Cannot cancel staging manifest already assigned to a truck load");
        }
        manifest.setStatus("CANCELLED");
        manifest.setCancelReason(reason != null && !reason.isBlank() ? reason : "Cancelled by supervisor");
        return stagingRepository.save(manifest);
    }

    public StagingLaneManifest getByStagingNumber(String stagingNumber) {
        String tenantId = TenantContext.getTenantId();
        String warehouseId = requireWarehouseId();
        return stagingRepository.findByTenantIdAndWarehouseIdAndStagingNumber(tenantId, warehouseId, stagingNumber)
                .orElseThrow(() -> new IllegalArgumentException("Staging manifest not found: " + stagingNumber));
    }

    public List<StagingLaneManifest> listStagingManifests(String status, String stagingLocationCode, String dockDoorCode) {
        String tenantId = TenantContext.getTenantId();
        String warehouseId = requireWarehouseId();
        if (stagingLocationCode != null && !stagingLocationCode.isBlank()) {
            return stagingRepository.findByTenantIdAndWarehouseIdAndStagingLocationCodeAndStatusIn(
                    tenantId, warehouseId, stagingLocationCode, OPEN_STAGING_STATUSES);
        }
        if (dockDoorCode != null && !dockDoorCode.isBlank()) {
            return stagingRepository.findByTenantIdAndWarehouseIdAndDockDoorCodeAndStatusIn(
                    tenantId, warehouseId, dockDoorCode, OPEN_STAGING_STATUSES);
        }
        if (status != null && !status.isBlank()) {
            return stagingRepository.findByTenantIdAndWarehouseIdAndStatus(tenantId, warehouseId, status.toUpperCase());
        }
        return stagingRepository.findByTenantIdAndWarehouseId(tenantId, warehouseId);
    }

    // --- Helpers ---

    private boolean isCompatibleGrouping(
            StagingLaneManifest existing, CreateStagingManifestRequest req, String stagingMode) {
        if (!existing.getStagingMode().equalsIgnoreCase(stagingMode)) {
            return false;
        }
        if ("BY_ROUTE".equals(stagingMode) && req.getRouteCode() != null && existing.getRouteCode() != null) {
            return existing.getRouteCode().equalsIgnoreCase(req.getRouteCode());
        }
        if ("BY_CUSTOMER".equals(stagingMode) && req.getCustomerCode() != null && existing.getCustomerCode() != null) {
            return existing.getCustomerCode().equalsIgnoreCase(req.getCustomerCode());
        }
        if ("BY_ORDER".equals(stagingMode)) {
            return false;
        }
        return true; // BY_DOCK consolidates all orders bound for the same staging dock lane
    }

    private void recalculateTotals(StagingLaneManifest manifest) {
        int expected = manifest.getHandlingUnits().size();
        int staged = (int) manifest.getHandlingUnits().stream()
                .filter(u -> "STAGED".equals(u.getUnitStatus()) || "ASSIGNED_TO_LOAD".equals(u.getUnitStatus()))
                .count();
        double stagedWt = manifest.getHandlingUnits().stream()
                .filter(u -> "STAGED".equals(u.getUnitStatus()) || "ASSIGNED_TO_LOAD".equals(u.getUnitStatus()))
                .mapToDouble(u -> u.getGrossWeightKg() != null ? u.getGrossWeightKg() : 0.0)
                .sum();

        manifest.setTotalExpectedUnits(expected);
        manifest.setTotalStagedUnits(staged);
        manifest.setTotalStagedWeightKg(Math.round(stagedWt * 1000.0) / 1000.0);
    }

    private String firstNonBlank(String primary, String secondary) {
        if (primary != null && !primary.isBlank() && !"null".equalsIgnoreCase(primary)) {
            return primary.trim();
        }
        if (secondary != null && !secondary.isBlank() && !"null".equalsIgnoreCase(secondary)) {
            return secondary.trim();
        }
        return null;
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
}