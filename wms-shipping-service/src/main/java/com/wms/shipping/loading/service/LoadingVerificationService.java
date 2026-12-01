package com.wms.shipping.loading.service;

import com.wms.common.outbox.OutboxPublisher;
import com.wms.common.tenant.TenantContext;
import com.wms.shipping.load.model.PlannedLoadUnit;
import com.wms.shipping.load.model.TruckLoad;
import com.wms.shipping.load.service.TruckLoadService;
import com.wms.shipping.loading.dto.CompleteLoadingSealRequest;
import com.wms.shipping.loading.dto.ScanLoadUnitRequest;
import com.wms.shipping.loading.dto.StartLoadingSessionRequest;
import com.wms.shipping.loading.model.LoadedUnitScanRecord;
import com.wms.shipping.loading.model.LoadingExceptionLog;
import com.wms.shipping.loading.model.LoadingVerificationSession;
import com.wms.shipping.loading.repository.LoadingVerificationRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

@Service
@RequiredArgsConstructor
public class LoadingVerificationService {

    private static final String OUTBOUND_SHIPPING_TOPIC = "wms.outbound.shipping";
    private static final List<String> ACTIVE_STATUSES =
            List.of("READY_FOR_LOADING", "LOADING_IN_PROGRESS", "VERIFIED_AND_SEALED");

    private final LoadingVerificationRepository verificationRepository;
    private final TruckLoadService truckLoadService;
    private final OutboxPublisher outboxPublisher;

    /**
     * Opens (or returns existing active) LoadingVerificationSession for a docked TruckLoad.
     */
    @Transactional
    public LoadingVerificationSession startOrGetSession(StartLoadingSessionRequest req) {
        String tenantId = TenantContext.getTenantId();
        String warehouseId = requireWarehouseId();

        Optional<LoadingVerificationSession> existingOpt = verificationRepository
                .findFirstByTenantIdAndWarehouseIdAndLoadNumberAndStatusInOrderByCreatedAtDesc(
                        tenantId, warehouseId, req.getLoadNumber().trim(), ACTIVE_STATUSES);
        if (existingOpt.isPresent()) {
            return existingOpt.get();
        }

        TruckLoad load = truckLoadService.getByLoadNumber(req.getLoadNumber().trim());
        if (!"DOCKED_FOR_LOADING".equals(load.getStatus()) && !"LOADING_IN_PROGRESS".equals(load.getStatus())) {
            throw new IllegalStateException(String.format(
                    "TruckLoad %s must be DOCKED_FOR_LOADING before starting loading verification (current: %s)",
                    load.getLoadNumber(), load.getStatus()
            ));
        }
        if (load.getPlannedUnits() == null || load.getPlannedUnits().isEmpty()) {
            throw new IllegalStateException("TruckLoad " + load.getLoadNumber() + " has zero planned handling units");
        }
        if (load.getOutboundDockDoorCode() == null || load.getOutboundDockDoorCode().isBlank()
                || load.getVehicleNumber() == null || load.getVehicleNumber().isBlank()) {
            throw new IllegalStateException("TruckLoad must have both vehicleNumber and outboundDockDoorCode assigned");
        }

        if (req.getScannedDockDoorCode() != null && !req.getScannedDockDoorCode().isBlank()
                && !load.getOutboundDockDoorCode().equalsIgnoreCase(req.getScannedDockDoorCode().trim())) {
            throw new IllegalArgumentException(String.format(
                    "Dock door scan mismatch: load %s is assigned to %s, scanned %s",
                    load.getLoadNumber(), load.getOutboundDockDoorCode(), req.getScannedDockDoorCode()
            ));
        }
        if (req.getScannedVehicleNumber() != null && !req.getScannedVehicleNumber().isBlank()
                && !load.getVehicleNumber().equalsIgnoreCase(req.getScannedVehicleNumber().trim())) {
            throw new IllegalArgumentException(String.format(
                    "Vehicle scan mismatch: load %s expects %s, scanned %s",
                    load.getLoadNumber(), load.getVehicleNumber(), req.getScannedVehicleNumber()
            ));
        }

        String verificationNo = (req.getVerificationNumber() != null && !req.getVerificationNumber().isBlank())
                ? req.getVerificationNumber().trim()
                : "LDV-" + UUID.randomUUID().toString().substring(0, 8).toUpperCase();

        List<LoadedUnitScanRecord> expectedUnits = new ArrayList<>();
        for (PlannedLoadUnit pu : load.getPlannedUnits()) {
            boolean alreadyLoaded = "LOADED_ON_TRUCK".equalsIgnoreCase(pu.getLoadStatus());
            expectedUnits.add(LoadedUnitScanRecord.builder()
                    .loadingSequence(pu.getLoadingSequence())
                    .stopSequence(pu.getStopSequence())
                    .handlingUnitLpn(pu.getHandlingUnitLpn())
                    .unitType(pu.getUnitType())
                    .sscc18Barcode(pu.getSscc18Barcode())
                    .trackingNumber(pu.getTrackingNumber())
                    .orderNumber(pu.getOrderNumber())
                    .stagingNumber(pu.getStagingNumber())
                    .stagingLocationCode(pu.getStagingLocationCode())
                    .customerCode(pu.getCustomerCode())
                    .grossWeightKg(pu.getGrossWeightKg())
                    .verificationStatus(alreadyLoaded ? "VERIFIED_LOADED" : "PENDING")
                    .verifiedByOperatorId(pu.getLoadedByOperatorId())
                    .verifiedAt(pu.getLoadedAt())
                    .build());
        }

        expectedUnits.sort(Comparator.comparingInt(u -> u.getLoadingSequence() != null ? u.getLoadingSequence() : 9999));

        LoadingVerificationSession session = new LoadingVerificationSession();
        session.setTenantId(tenantId);
        session.setWarehouseId(warehouseId);
        session.setVerificationNumber(verificationNo);
        session.setLoadNumber(load.getLoadNumber());
        session.setOwnerCustomerCode(load.getOwnerCustomerCode());
        session.setCarrierCode(load.getCarrierCode());
        session.setRouteCode(load.getRouteCode());
        session.setOutboundDockDoorCode(load.getOutboundDockDoorCode());
        session.setVehicleNumber(load.getVehicleNumber());
        session.setDriverName(load.getDriverName());
        session.setEnforceLoadingSequence(req.isEnforceLoadingSequence());
        session.setUnits(expectedUnits);
        session.setLeadLoaderOperatorId(req.getOperatorId());
        session.setStatus("READY_FOR_LOADING");
        session.setCustomAttributes(req.getCustomAttributes());
        recalculateVerificationTotals(session);

        LoadingVerificationSession saved = verificationRepository.save(session);

        outboxPublisher.recordEvent(
                tenantId,
                "LoadingVerificationSession",
                saved.getId(),
                "LOADING_SESSION_OPENED",
                OUTBOUND_SHIPPING_TOPIC,
                Map.ofEntries(
                        Map.entry("tenantId", tenantId),
                        Map.entry("warehouseId", warehouseId),
                        Map.entry("verificationNumber", saved.getVerificationNumber()),
                        Map.entry("loadNumber", saved.getLoadNumber()),
                        Map.entry("outboundDockDoorCode", saved.getOutboundDockDoorCode()),
                        Map.entry("vehicleNumber", saved.getVehicleNumber()),
                        Map.entry("totalExpectedUnits", saved.getTotalExpectedUnits())
                )
        );
        return saved;
    }

    /**
     * RF Handheld barcode scan confirmation when loading a Carton or Master Pallet onto a truck:
     * 1. Verifies Dock Door and Vehicle barcode match the active load (blocks wrong-dock/wrong-truck loads).
     * 2. Matches scanned LPN or GS1 SSCC-18 against the TruckLoad manifest (logs exception on misload).
     * 3. Checks LIFO sequence if enforceLoadingSequence == true.
     * 4. Synchronizes LOADED_ON_TRUCK onto TruckLoad (Module 21).
     */
    @Transactional
    public LoadingVerificationSession scanAndVerifyUnit(String verificationNumber, ScanLoadUnitRequest req) {
        String tenantId = TenantContext.getTenantId();
        String warehouseId = requireWarehouseId();

        LoadingVerificationSession session = getByVerificationNumber(verificationNumber);
        if ("VERIFIED_AND_SEALED".equals(session.getStatus()) || "CANCELLED".equals(session.getStatus())) {
            throw new IllegalStateException("Loading verification session is closed: " + session.getStatus());
        }

        Instant now = Instant.now();
        String scannedDock = req.getScannedDockDoorCode().trim();
        String scannedVehicle = req.getScannedVehicleNumber().trim();
        String scannedBarcode = req.getScannedHandlingUnitBarcode().trim();

        // 1. Dock & Vehicle Verification
        if (!session.getOutboundDockDoorCode().equalsIgnoreCase(scannedDock)) {
            recordAndSaveException(session, "DOCK_MISMATCH", scannedDock, session.getOutboundDockDoorCode(),
                    "Operator scanned wrong loading dock door", req.getOperatorId(), now);
            throw new IllegalArgumentException(String.format(
                    "Wrong dock door scanned: expected %s but scanned %s",
                    session.getOutboundDockDoorCode(), scannedDock
            ));
        }

        if (!session.getVehicleNumber().equalsIgnoreCase(scannedVehicle)) {
            recordAndSaveException(session, "VEHICLE_MISMATCH", scannedVehicle, session.getVehicleNumber(),
                    "Operator scanned wrong vehicle/trailer at dock " + scannedDock, req.getOperatorId(), now);
            throw new IllegalArgumentException(String.format(
                    "Wrong vehicle scanned: expected %s at dock %s but scanned %s",
                    session.getVehicleNumber(), scannedDock, scannedVehicle
            ));
        }

        // 2. Match Handling Unit LPN or SSCC-18 against manifest
        Optional<LoadedUnitScanRecord> unitOpt = session.getUnits().stream()
                .filter(u -> u.getHandlingUnitLpn().equalsIgnoreCase(scannedBarcode)
                        || (u.getSscc18Barcode() != null && u.getSscc18Barcode().equalsIgnoreCase(scannedBarcode)))
                .findFirst();

        if (unitOpt.isEmpty()) {
            recordAndSaveException(session, "WRONG_TRUCK_MISLOAD", scannedBarcode, session.getLoadNumber(),
                    "Handling unit does not belong to truck load " + session.getLoadNumber(), req.getOperatorId(), now);

            outboxPublisher.recordEvent(
                    tenantId,
                    "LoadingVerificationSession",
                    session.getId(),
                    "LOADING_MISLOAD_PREVENTED",
                    OUTBOUND_SHIPPING_TOPIC,
                    Map.ofEntries(
                            Map.entry("tenantId", tenantId),
                            Map.entry("warehouseId", warehouseId),
                            Map.entry("verificationNumber", session.getVerificationNumber()),
                            Map.entry("loadNumber", session.getLoadNumber()),
                            Map.entry("outboundDockDoorCode", session.getOutboundDockDoorCode()),
                            Map.entry("vehicleNumber", session.getVehicleNumber()),
                            Map.entry("scannedBarcode", scannedBarcode),
                            Map.entry("operatorId", req.getOperatorId())
                    )
            );

            throw new IllegalArgumentException(String.format(
                    "MISLOAD BLOCKED: Barcode %s does not belong to TruckLoad %s (Vehicle %s)",
                    scannedBarcode, session.getLoadNumber(), session.getVehicleNumber()
            ));
        }

        LoadedUnitScanRecord targetUnit = unitOpt.get();
        if ("VERIFIED_LOADED".equals(targetUnit.getVerificationStatus())) {
            recordAndSaveException(session, "DUPLICATE_SCAN", scannedBarcode, targetUnit.getHandlingUnitLpn(),
                    "Handling unit already verified on board", req.getOperatorId(), now);
            throw new IllegalStateException("Handling unit " + targetUnit.getHandlingUnitLpn() + " is already verified on truck");
        }

        // 3. Enforce LIFO Loading Sequence if configured for multi-stop routes
        if (session.isEnforceLoadingSequence() && !req.isBypassSequenceCheck()) {
            Optional<LoadedUnitScanRecord> nextExpectedSeqUnit = session.getUnits().stream()
                    .filter(u -> "PENDING".equals(u.getVerificationStatus()))
                    .min(Comparator.comparingInt(u -> u.getLoadingSequence() != null ? u.getLoadingSequence() : 9999));

            if (nextExpectedSeqUnit.isPresent()
                    && !nextExpectedSeqUnit.get().getHandlingUnitLpn().equalsIgnoreCase(targetUnit.getHandlingUnitLpn())) {
                LoadedUnitScanRecord expected = nextExpectedSeqUnit.get();
                recordAndSaveException(session, "OUT_OF_LIFO_SEQUENCE", targetUnit.getHandlingUnitLpn(),
                        expected.getHandlingUnitLpn() + " (Seq #" + expected.getLoadingSequence() + ")",
                        "Attempted to load sequence #" + targetUnit.getLoadingSequence() + " before #" + expected.getLoadingSequence(),
                        req.getOperatorId(), now);
                throw new IllegalStateException(String.format(
                        "LIFO Sequence Violation: load %s (Seq #%d, Stop #%d) before %s (Seq #%d, Stop #%d)",
                        expected.getHandlingUnitLpn(), expected.getLoadingSequence(), expected.getStopSequence(),
                        targetUnit.getHandlingUnitLpn(), targetUnit.getLoadingSequence(), targetUnit.getStopSequence()
                ));
            }
        }

        // 4. Mark verified on session and propagate to TruckLoad (Module 21)
        targetUnit.setVerificationStatus("VERIFIED_LOADED");
        targetUnit.setScannedBarcodeValue(scannedBarcode);
        targetUnit.setVerifiedByOperatorId(req.getOperatorId());
        targetUnit.setVerifiedAt(now);

        if (session.getStartedAt() == null) {
            session.setStartedAt(now);
        }
        session.setLeadLoaderOperatorId(req.getOperatorId());
        session.setStatus("LOADING_IN_PROGRESS");
        recalculateVerificationTotals(session);

        truckLoadService.recordUnitLoaded(session.getLoadNumber(), targetUnit.getHandlingUnitLpn(), req.getOperatorId());
        LoadingVerificationSession saved = verificationRepository.save(session);

        outboxPublisher.recordEvent(
                tenantId,
                "LoadingVerificationSession",
                saved.getId() + ":" + targetUnit.getHandlingUnitLpn(),
                "HANDLING_UNIT_LOADED",
                OUTBOUND_SHIPPING_TOPIC,
                Map.ofEntries(
                        Map.entry("tenantId", tenantId),
                        Map.entry("warehouseId", warehouseId),
                        Map.entry("verificationNumber", saved.getVerificationNumber()),
                        Map.entry("loadNumber", saved.getLoadNumber()),
                        Map.entry("handlingUnitLpn", targetUnit.getHandlingUnitLpn()),
                        Map.entry("orderNumber", safeStr(targetUnit.getOrderNumber(), "")),
                        Map.entry("verifiedCount", saved.getTotalVerifiedUnits()),
                        Map.entry("expectedCount", saved.getTotalExpectedUnits()),
                        Map.entry("loadedBy", req.getOperatorId())
                )
        );
        return saved;
    }

    /**
     * Pulls a previously scanned unit back off the truck prior to trailer sealing (e.g., damaged box).
     */
    @Transactional
    public LoadingVerificationSession unloadUnit(String verificationNumber, String handlingUnitLpn, String operatorId, String reason) {
        LoadingVerificationSession session = getByVerificationNumber(verificationNumber);
        if ("VERIFIED_AND_SEALED".equals(session.getStatus()) || "CANCELLED".equals(session.getStatus())) {
            throw new IllegalStateException("Cannot unload unit from closed verification session: " + session.getStatus());
        }

        LoadedUnitScanRecord unit = session.getUnits().stream()
                .filter(u -> u.getHandlingUnitLpn().equalsIgnoreCase(handlingUnitLpn.trim()))
                .findFirst()
                .orElseThrow(() -> new IllegalArgumentException("Handling unit not found in session: " + handlingUnitLpn));

        if (!"VERIFIED_LOADED".equals(unit.getVerificationStatus())) {
            throw new IllegalStateException("Handling unit is not currently loaded on truck: " + handlingUnitLpn);
        }

        unit.setVerificationStatus("PENDING");
        unit.setScannedBarcodeValue(null);
        unit.setVerifiedByOperatorId(null);
        unit.setVerifiedAt(null);

        session.getExceptions().add(LoadingExceptionLog.builder()
                .exceptionType("UNIT_UNLOADED")
                .scannedBarcode(handlingUnitLpn.trim())
                .details(reason != null ? reason : "Pulled back off truck before sealing")
                .operatorId(operatorId)
                .occurredAt(Instant.now())
                .build());

        recalculateVerificationTotals(session);
        truckLoadService.recordUnitUnloaded(session.getLoadNumber(), unit.getHandlingUnitLpn());
        return verificationRepository.save(session);
    }

    /**
     * Finalizes dock loading verification, records the physical trailer door seal number,
     * transitions TruckLoad to LOADED_VERIFIED, and emits LOADING_VERIFIED_AND_SEALED
     * for Module 23 (Shipment Release).
     */
    @Transactional
    public LoadingVerificationSession completeAndSealTrailer(String verificationNumber, CompleteLoadingSealRequest req) {
        String tenantId = TenantContext.getTenantId();
        String warehouseId = requireWarehouseId();

        LoadingVerificationSession session = getByVerificationNumber(verificationNumber);
        if ("VERIFIED_AND_SEALED".equals(session.getStatus())) {
            return session;
        }
        if ("CANCELLED".equals(session.getStatus())) {
            throw new IllegalStateException("Cannot finalize a CANCELLED loading verification session");
        }

        List<LoadedUnitScanRecord> unverifiedUnits = session.getUnits().stream()
                .filter(u -> !"VERIFIED_LOADED".equals(u.getVerificationStatus()))
                .toList();

        if (!unverifiedUnits.isEmpty() && !req.isAllowShortLoadClose()) {
            throw new IllegalStateException(String.format(
                    "Cannot seal trailer: %d of %d planned unit(s) have not been scanned onto truck %s (missing: %s)",
                    unverifiedUnits.size(), session.getTotalExpectedUnits(), session.getVehicleNumber(),
                    unverifiedUnits.getFirst().getHandlingUnitLpn()
            ));
        }

        Instant now = Instant.now();
        for (LoadedUnitScanRecord missing : unverifiedUnits) {
            missing.setVerificationStatus("SHORT_LOADED");
            session.getExceptions().add(LoadingExceptionLog.builder()
                    .exceptionType("SHORT_LOAD")
                    .scannedBarcode(missing.getHandlingUnitLpn())
                    .details("Approved short-load closure by " + req.getOperatorId())
                    .operatorId(req.getOperatorId())
                    .occurredAt(now)
                    .build());
        }

        String trailerSeal = req.getTrailerSealNumber().trim();
        session.setTrailerSealNumber(trailerSeal);
        session.setSealVerificationRemarks(req.getSealVerificationRemarks());
        session.setLeadLoaderOperatorId(req.getOperatorId());
        session.setCompletedAt(now);
        session.setStatus("VERIFIED_AND_SEALED");
        recalculateVerificationTotals(session);

        truckLoadService.markLoadingVerified(session.getLoadNumber(), trailerSeal);
        LoadingVerificationSession saved = verificationRepository.save(session);

        List<String> loadedLpns = saved.getUnits().stream()
                .filter(u -> "VERIFIED_LOADED".equals(u.getVerificationStatus()))
                .map(LoadedUnitScanRecord::getHandlingUnitLpn)
                .toList();

        outboxPublisher.recordEvent(
                tenantId,
                "LoadingVerificationSession",
                saved.getId(),
                "LOADING_VERIFIED_AND_SEALED",
                OUTBOUND_SHIPPING_TOPIC,
                Map.ofEntries(
                        Map.entry("tenantId", tenantId),
                        Map.entry("warehouseId", warehouseId),
                        Map.entry("verificationNumber", saved.getVerificationNumber()),
                        Map.entry("loadNumber", saved.getLoadNumber()),
                        Map.entry("outboundDockDoorCode", saved.getOutboundDockDoorCode()),
                        Map.entry("vehicleNumber", saved.getVehicleNumber()),
                        Map.entry("trailerSealNumber", saved.getTrailerSealNumber()),
                        Map.entry("totalVerifiedUnits", saved.getTotalVerifiedUnits()),
                        Map.entry("totalShortUnits", saved.getTotalShortUnits()),
                        Map.entry("totalVerifiedWeightKg", saved.getTotalVerifiedWeightKg()),
                        Map.entry("verifiedHandlingUnitLpns", loadedLpns),
                        Map.entry("verifiedBy", req.getOperatorId())
                )
        );
        return saved;
    }

    public LoadingVerificationSession getByVerificationNumber(String verificationNumber) {
        String tenantId = TenantContext.getTenantId();
        String warehouseId = requireWarehouseId();
        return verificationRepository
                .findByTenantIdAndWarehouseIdAndVerificationNumber(tenantId, warehouseId, verificationNumber)
                .orElseThrow(() -> new IllegalArgumentException("Loading verification session not found: " + verificationNumber));
    }

    public List<LoadingVerificationSession> listSessions(String status) {
        String tenantId = TenantContext.getTenantId();
        String warehouseId = requireWarehouseId();
        if (status != null && !status.isBlank()) {
            return verificationRepository.findByTenantIdAndWarehouseIdAndStatus(tenantId, warehouseId, status.toUpperCase());
        }
        return verificationRepository.findByTenantIdAndWarehouseId(tenantId, warehouseId);
    }

    // --- Helpers ---

    private void recordAndSaveException(
            LoadingVerificationSession session,
            String exceptionType,
            String scannedBarcode,
            String expectedValue,
            String details,
            String operatorId,
            Instant occurredAt) {

        session.getExceptions().add(LoadingExceptionLog.builder()
                .exceptionType(exceptionType)
                .scannedBarcode(scannedBarcode)
                .expectedValue(expectedValue)
                .details(details)
                .operatorId(operatorId)
                .occurredAt(occurredAt)
                .build());
        verificationRepository.save(session);
    }

    private void recalculateVerificationTotals(LoadingVerificationSession session) {
        int expected = session.getUnits().size();
        int verified = (int) session.getUnits().stream()
                .filter(u -> "VERIFIED_LOADED".equals(u.getVerificationStatus()))
                .count();
        int shortCount = (int) session.getUnits().stream()
                .filter(u -> "SHORT_LOADED".equals(u.getVerificationStatus()))
                .count();
        double verifiedWeight = session.getUnits().stream()
                .filter(u -> "VERIFIED_LOADED".equals(u.getVerificationStatus()))
                .mapToDouble(u -> u.getGrossWeightKg() != null ? u.getGrossWeightKg() : 0.0)
                .sum();

        session.setTotalExpectedUnits(expected);
        session.setTotalVerifiedUnits(verified);
        session.setTotalShortUnits(shortCount);
        session.setTotalVerifiedWeightKg(Math.round(verifiedWeight * 1000.0) / 1000.0);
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