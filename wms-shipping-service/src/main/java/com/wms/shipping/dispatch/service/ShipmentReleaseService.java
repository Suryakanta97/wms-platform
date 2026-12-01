package com.wms.shipping.dispatch.service;

import com.wms.common.outbox.OutboxPublisher;
import com.wms.common.tenant.TenantContext;
import com.wms.shipping.dispatch.dto.PrepareShipmentDispatchRequest;
import com.wms.shipping.dispatch.dto.ReleaseAndDispatchRequest;
import com.wms.shipping.dispatch.model.DispatchValidationCheck;
import com.wms.shipping.dispatch.model.DispatchedOrderSummary;
import com.wms.shipping.dispatch.model.ShipmentDispatch;
import com.wms.shipping.dispatch.repository.ShipmentDispatchRepository;
import com.wms.shipping.label.model.ShippingLabel;
import com.wms.shipping.label.repository.ShippingLabelRepository;
import com.wms.shipping.load.model.PlannedLoadUnit;
import com.wms.shipping.load.model.TruckLoad;
import com.wms.shipping.load.service.TruckLoadService;
import com.wms.shipping.loading.model.LoadingVerificationSession;
import com.wms.shipping.loading.repository.LoadingVerificationRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

@Service
@RequiredArgsConstructor
public class ShipmentReleaseService {

    private static final String OUTBOUND_SHIPPING_TOPIC = "wms.outbound.shipping";
    private static final List<String> OPEN_DISPATCH_STATUSES =
            List.of("PENDING_VALIDATION", "VALIDATED_READY", "HELD", "DISPATCHED");

    private final ShipmentDispatchRepository dispatchRepository;
    private final TruckLoadService truckLoadService;
    private final LoadingVerificationRepository loadingVerificationRepository;
    private final ShippingLabelRepository labelRepository;
    private final OutboxPublisher outboxPublisher;

    /**
     * Builds and validates a ShipmentDispatch manifest from a verified TruckLoad:
     * 1. Confirms LoadingVerificationSession is VERIFIED_AND_SEALED with a physical trailer seal.
     * 2. Verifies shipping/SSCC labels exist for all loaded handling units.
     * 3. Checks regulatory documents (E-Way Bill / Invoice) when required by customer policy.
     * 4. Generates BOL number and sets status to VALIDATED_READY (or HELD if a mandatory check fails).
     */
    @Transactional
    public ShipmentDispatch prepareAndValidateDispatch(PrepareShipmentDispatchRequest req) {
        String tenantId = TenantContext.getTenantId();
        String warehouseId = requireWarehouseId();

        String loadNumber = req.getLoadNumber().trim();
        Optional<ShipmentDispatch> existingOpt = dispatchRepository
                .findFirstByTenantIdAndWarehouseIdAndLoadNumberAndStatusInOrderByCreatedAtDesc(
                        tenantId, warehouseId, loadNumber, OPEN_DISPATCH_STATUSES);
        if (existingOpt.isPresent()) {
            ShipmentDispatch existing = existingOpt.get();
            if ("DISPATCHED".equals(existing.getStatus())) {
                return existing;
            }
            // Refresh compliance docs and re-run validation checks
            if (req.getEWayBillNumber() != null && !req.getEWayBillNumber().isBlank()) {
                existing.setEWayBillNumber(req.getEWayBillNumber().trim());
            }
            if (req.getCommercialInvoiceNumber() != null && !req.getCommercialInvoiceNumber().isBlank()) {
                existing.setCommercialInvoiceNumber(req.getCommercialInvoiceNumber().trim());
            }
            if (req.getProNumber() != null && !req.getProNumber().isBlank()) {
                existing.setProNumber(req.getProNumber().trim());
            }
            TruckLoad load = truckLoadService.getByLoadNumber(loadNumber);
            List<DispatchValidationCheck> refreshedChecks = runPreDispatchChecks(
                    tenantId, warehouseId, load, existing, req.isRequireAllUnitsLabeled(), req.isRequireEWayBill());
            existing.setValidationChecks(refreshedChecks);
            boolean allMandatoryOk = refreshedChecks.stream().allMatch(c -> !c.isMandatory() || c.isPassed());
            existing.setStatus(allMandatoryOk ? "VALIDATED_READY" : "HELD");
            existing.setValidatedByOperatorId(req.getOperatorId());
            existing.setValidatedAt(Instant.now());
            return dispatchRepository.save(existing);
        }

        TruckLoad load = truckLoadService.getByLoadNumber(loadNumber);
        if (!"LOADED_VERIFIED".equals(load.getStatus())) {
            throw new IllegalStateException(String.format(
                    "TruckLoad %s must be LOADED_VERIFIED before preparing shipment release (current: %s)",
                    loadNumber, load.getStatus()
            ));
        }

        Optional<LoadingVerificationSession> verifyOpt = loadingVerificationRepository
                .findFirstByTenantIdAndWarehouseIdAndLoadNumberAndStatusInOrderByCreatedAtDesc(
                        tenantId, warehouseId, loadNumber, List.of("VERIFIED_AND_SEALED"));

        String shipmentNo = (req.getShipmentNumber() != null && !req.getShipmentNumber().isBlank())
                ? req.getShipmentNumber().trim()
                : "SHP-" + UUID.randomUUID().toString().substring(0, 8).toUpperCase();

        ShipmentDispatch dispatch = new ShipmentDispatch();
        dispatch.setTenantId(tenantId);
        dispatch.setWarehouseId(warehouseId);
        dispatch.setShipmentNumber(shipmentNo);
        dispatch.setLoadNumber(load.getLoadNumber());
        dispatch.setVerificationNumber(verifyOpt.map(LoadingVerificationSession::getVerificationNumber).orElse(null));
        dispatch.setOwnerCustomerCode(load.getOwnerCustomerCode());
        dispatch.setCarrierCode(load.getCarrierCode());
        dispatch.setTransporterName(load.getTransporterName());
        dispatch.setRouteCode(load.getRouteCode());
        dispatch.setOutboundDockDoorCode(load.getOutboundDockDoorCode());
        dispatch.setVehicleNumber(load.getVehicleNumber());
        dispatch.setDriverName(load.getDriverName());
        dispatch.setDriverPhone(load.getDriverPhone());
        dispatch.setTrailerSealNumber(load.getTrailerSealNumber());
        dispatch.setBolNumber("BOL-" + UUID.randomUUID().toString().substring(0, 8).toUpperCase());
        dispatch.setProNumber(req.getProNumber());
        dispatch.setEWayBillNumber(req.getEWayBillNumber());
        dispatch.setCommercialInvoiceNumber(req.getCommercialInvoiceNumber());
        dispatch.setCustomAttributes(req.getCustomAttributes());

        // Aggregate loaded units into per-SalesOrder summaries
        List<PlannedLoadUnit> loadedUnits = load.getPlannedUnits().stream()
                .filter(u -> "LOADED_ON_TRUCK".equalsIgnoreCase(u.getLoadStatus()))
                .toList();

        Map<String, DispatchedOrderSummary> orderSummaryMap = new LinkedHashMap<>();
        List<String> allLoadedLpns = new ArrayList<>();
        double totalWeight = 0.0;

        for (PlannedLoadUnit unit : loadedUnits) {
            allLoadedLpns.add(unit.getHandlingUnitLpn());
            double unitWt = unit.getGrossWeightKg() != null ? unit.getGrossWeightKg() : 0.0;
            totalWeight += unitWt;

            String ordNo = (unit.getOrderNumber() != null && !unit.getOrderNumber().isBlank())
                    ? unit.getOrderNumber()
                    : "UNLINKED_ORDER";

            DispatchedOrderSummary summary = orderSummaryMap.computeIfAbsent(ordNo, k -> DispatchedOrderSummary.builder()
                    .orderNumber(ordNo)
                    .customerCode(unit.getCustomerCode())
                    .customerName(unit.getCustomerName())
                    .cartonCount(0)
                    .totalWeightKg(0.0)
                    .handlingUnitLpns(new ArrayList<>())
                    .trackingNumbers(new ArrayList<>())
                    .build());

            summary.setCartonCount(summary.getCartonCount() + 1);
            summary.setTotalWeightKg(Math.round((summary.getTotalWeightKg() + unitWt) * 1000.0) / 1000.0);
            summary.getHandlingUnitLpns().add(unit.getHandlingUnitLpn());
            if (unit.getTrackingNumber() != null && !unit.getTrackingNumber().isBlank()
                    && !summary.getTrackingNumbers().contains(unit.getTrackingNumber())) {
                summary.getTrackingNumbers().add(unit.getTrackingNumber());
            }
        }

        List<String> distinctOrders = new ArrayList<>(orderSummaryMap.keySet());
        dispatch.setOrderNumbers(distinctOrders);
        dispatch.setDispatchedHandlingUnitLpns(allLoadedLpns);
        dispatch.setOrderSummaries(new ArrayList<>(orderSummaryMap.values()));
        dispatch.setTotalOrders(distinctOrders.size());
        dispatch.setTotalDispatchedUnits(allLoadedLpns.size());
        dispatch.setTotalDispatchedWeightKg(Math.round(totalWeight * 1000.0) / 1000.0);

        List<DispatchValidationCheck> checks = runPreDispatchChecks(
                tenantId, warehouseId, load, dispatch, req.isRequireAllUnitsLabeled(), req.isRequireEWayBill());
        dispatch.setValidationChecks(checks);

        boolean allMandatoryPassed = checks.stream().allMatch(c -> !c.isMandatory() || c.isPassed());
        dispatch.setStatus(allMandatoryPassed ? "VALIDATED_READY" : "HELD");
        dispatch.setValidatedByOperatorId(req.getOperatorId());
        dispatch.setValidatedAt(Instant.now());

        ShipmentDispatch saved = dispatchRepository.save(dispatch);

        outboxPublisher.recordEvent(
                tenantId,
                "ShipmentDispatch",
                saved.getId(),
                "SHIPMENT_VALIDATED",
                OUTBOUND_SHIPPING_TOPIC,
                Map.ofEntries(
                        Map.entry("tenantId", tenantId),
                        Map.entry("warehouseId", warehouseId),
                        Map.entry("shipmentNumber", saved.getShipmentNumber()),
                        Map.entry("loadNumber", saved.getLoadNumber()),
                        Map.entry("bolNumber", saved.getBolNumber()),
                        Map.entry("status", saved.getStatus()),
                        Map.entry("totalOrders", saved.getTotalOrders()),
                        Map.entry("totalDispatchedUnits", saved.getTotalDispatchedUnits())
                )
        );
        return saved;
    }

    /**
     * Releases the validated shipment, generates the Gate-Out Pass, marks TruckLoad DISPATCHED,
     * and emits SHIPMENT_DISPATCHED to update Sales Orders (Module 12) and deduct Inventory (Module 10).
     */
    @Transactional
    public ShipmentDispatch releaseAndDispatch(String shipmentNumber, ReleaseAndDispatchRequest req) {
        String tenantId = TenantContext.getTenantId();
        String warehouseId = requireWarehouseId();

        ShipmentDispatch dispatch = getByShipmentNumber(shipmentNumber);
        if ("DISPATCHED".equals(dispatch.getStatus())) {
            return dispatch;
        }
        if ("CANCELLED".equals(dispatch.getStatus())) {
            throw new IllegalStateException("Cannot dispatch a CANCELLED shipment: " + shipmentNumber);
        }

        if (req.getEWayBillNumber() != null && !req.getEWayBillNumber().isBlank()) {
            dispatch.setEWayBillNumber(req.getEWayBillNumber().trim());
        }
        if (req.getCommercialInvoiceNumber() != null && !req.getCommercialInvoiceNumber().isBlank()) {
            dispatch.setCommercialInvoiceNumber(req.getCommercialInvoiceNumber().trim());
        }
        if (req.getProNumber() != null && !req.getProNumber().isBlank()) {
            dispatch.setProNumber(req.getProNumber().trim());
        }

        // Verify physical trailer door seal confirmation if supplied
        if (req.getConfirmTrailerSealNumber() != null && !req.getConfirmTrailerSealNumber().isBlank()
                && dispatch.getTrailerSealNumber() != null
                && !dispatch.getTrailerSealNumber().equalsIgnoreCase(req.getConfirmTrailerSealNumber().trim())) {
            throw new IllegalArgumentException(String.format(
                    "Trailer seal mismatch at dispatch: recorded seal %s != confirmed seal %s",
                    dispatch.getTrailerSealNumber(), req.getConfirmTrailerSealNumber()
            ));
        }

        // Re-evaluate checks after any newly supplied compliance documents
        TruckLoad load = truckLoadService.getByLoadNumber(dispatch.getLoadNumber());
        List<DispatchValidationCheck> latestChecks = runPreDispatchChecks(
                tenantId, warehouseId, load, dispatch, true, false);
        dispatch.setValidationChecks(latestChecks);

        List<DispatchValidationCheck> failedMandatory = latestChecks.stream()
                .filter(c -> c.isMandatory() && !c.isPassed())
                .toList();

        if (!failedMandatory.isEmpty() && !req.isSupervisorOverrideValidation()) {
            throw new IllegalStateException(
                    "Shipment release blocked by failed pre-dispatch check: " + failedMandatory.getFirst().getDetails());
        }

        if ("HELD".equals(dispatch.getStatus()) && !req.isSupervisorOverrideValidation()) {
            throw new IllegalStateException(
                    "Shipment " + shipmentNumber + " is ON HOLD (" + dispatch.getHoldOrCancelReason()
                            + "). Set supervisorOverrideValidation=true to release.");
        }

        Instant now = Instant.now();
        String gateOutPass = "GOP-" + UUID.randomUUID().toString().substring(0, 8).toUpperCase();

        dispatch.setGateOutPassNumber(gateOutPass);
        dispatch.setReleasedByOperatorId(req.getOperatorId());
        dispatch.setDispatchedAt(now);
        dispatch.setStatus("DISPATCHED");
        if (req.isSupervisorOverrideValidation() && req.getOverrideReason() != null) {
            dispatch.setHoldOrCancelReason("OVERRIDDEN: " + req.getOverrideReason());
        }

        // Propagate DISPATCHED status to TruckLoad (Module 21)
        truckLoadService.markDispatched(dispatch.getLoadNumber());
        ShipmentDispatch saved = dispatchRepository.save(dispatch);

        outboxPublisher.recordEvent(
                tenantId,
                "ShipmentDispatch",
                saved.getId(),
                "SHIPMENT_DISPATCHED",
                OUTBOUND_SHIPPING_TOPIC,
                Map.ofEntries(
                        Map.entry("tenantId", tenantId),
                        Map.entry("warehouseId", warehouseId),
                        Map.entry("shipmentNumber", saved.getShipmentNumber()),
                        Map.entry("loadNumber", saved.getLoadNumber()),
                        Map.entry("bolNumber", saved.getBolNumber()),
                        Map.entry("gateOutPassNumber", saved.getGateOutPassNumber()),
                        Map.entry("carrierCode", safeStr(saved.getCarrierCode(), "")),
                        Map.entry("vehicleNumber", safeStr(saved.getVehicleNumber(), "")),
                        Map.entry("trailerSealNumber", safeStr(saved.getTrailerSealNumber(), "")),
                        Map.entry("orderNumbers", saved.getOrderNumbers()),
                        Map.entry("dispatchedHandlingUnitLpns", saved.getDispatchedHandlingUnitLpns()),
                        Map.entry("totalDispatchedUnits", saved.getTotalDispatchedUnits()),
                        Map.entry("totalDispatchedWeightKg", saved.getTotalDispatchedWeightKg()),
                        Map.entry("dispatchedBy", req.getOperatorId())
                )
        );
        return saved;
    }

    @Transactional
    public ShipmentDispatch placeOnHold(String shipmentNumber, String reason) {
        ShipmentDispatch dispatch = getByShipmentNumber(shipmentNumber);
        if ("DISPATCHED".equals(dispatch.getStatus())) {
            throw new IllegalStateException("Cannot place an already DISPATCHED shipment on hold");
        }
        dispatch.setStatus("HELD");
        dispatch.setHoldOrCancelReason(reason != null && !reason.isBlank() ? reason : "Placed on dispatch hold");
        return dispatchRepository.save(dispatch);
    }

    public ShipmentDispatch getByShipmentNumber(String shipmentNumber) {
        String tenantId = TenantContext.getTenantId();
        String warehouseId = requireWarehouseId();
        return dispatchRepository.findByTenantIdAndWarehouseIdAndShipmentNumber(tenantId, warehouseId, shipmentNumber)
                .orElseThrow(() -> new IllegalArgumentException("Shipment dispatch not found: " + shipmentNumber));
    }

    public List<ShipmentDispatch> listDispatches(String status) {
        String tenantId = TenantContext.getTenantId();
        String warehouseId = requireWarehouseId();
        if (status != null && !status.isBlank()) {
            return dispatchRepository.findByTenantIdAndWarehouseIdAndStatus(tenantId, warehouseId, status.toUpperCase());
        }
        return dispatchRepository.findByTenantIdAndWarehouseId(tenantId, warehouseId);
    }

    // --- Pre-Dispatch Gate Validation Engine ---

    private List<DispatchValidationCheck> runPreDispatchChecks(
            String tenantId,
            String warehouseId,
            TruckLoad load,
            ShipmentDispatch dispatch,
            boolean requireAllUnitsLabeled,
            boolean requireEWayBill) {

        List<DispatchValidationCheck> checks = new ArrayList<>();

        // Check 1: Trailer loading verification & seal integrity
        boolean sealOk = "LOADED_VERIFIED".equals(load.getStatus())
                && load.getTrailerSealNumber() != null && !load.getTrailerSealNumber().isBlank();
        checks.add(DispatchValidationCheck.builder()
                .checkCode("LOADING_SEAL_VERIFIED")
                .description("Trailer loading verified and physical door seal recorded")
                .passed(sealOk)
                .mandatory(true)
                .details(sealOk
                        ? "Load verified with seal " + load.getTrailerSealNumber()
                        : "Missing loading verification or trailer door seal")
                .build());

        // Check 2: Shipping / SSCC labels generated for loaded units
        int missingLabels = 0;
        for (String lpn : dispatch.getDispatchedHandlingUnitLpns()) {
            List<ShippingLabel> labels = labelRepository
                    .findByTenantIdAndWarehouseIdAndTargetLpn(tenantId, warehouseId, lpn)
                    .stream()
                    .filter(l -> !"VOIDED".equals(l.getStatus()))
                    .toList();
            if (labels.isEmpty()) {
                missingLabels++;
            }
        }
        boolean labelsOk = missingLabels == 0;
        checks.add(DispatchValidationCheck.builder()
                .checkCode("LABELS_GENERATED")
                .description("Valid non-voided shipping/pallet labels exist for all handling units")
                .passed(labelsOk)
                .mandatory(requireAllUnitsLabeled)
                .details(labelsOk
                        ? "All " + dispatch.getDispatchedHandlingUnitLpns().size() + " unit(s) have active labels"
                        : missingLabels + " handling unit(s) missing shipping/pallet labels")
                .build());

        // Check 3: Regulatory / E-Way Bill document check
        boolean docsOk = !requireEWayBill
                || (dispatch.getEWayBillNumber() != null && !dispatch.getEWayBillNumber().isBlank());
        checks.add(DispatchValidationCheck.builder()
                .checkCode("COMPLIANCE_DOCS_VERIFIED")
                .description("Transport & regulatory compliance documents verified")
                .passed(docsOk)
                .mandatory(requireEWayBill)
                .details(docsOk
                        ? "Compliance documentation verified (EWB: " + safeStr(dispatch.getEWayBillNumber(), "N/A") + ")"
                        : "Mandatory E-Way Bill number is missing")
                .build());

        // Check 4: Zero short-loaded units check
        boolean noShortUnits = load.getTotalLoadedUnits() != null
                && load.getTotalPlannedUnits() != null
                && load.getTotalLoadedUnits().equals(load.getTotalPlannedUnits());
        checks.add(DispatchValidationCheck.builder()
                .checkCode("NO_UNRESOLVED_EXCEPTIONS")
                .description("100% of planned load units verified on board")
                .passed(noShortUnits)
                .mandatory(false)
                .details(noShortUnits
                        ? "Loaded " + load.getTotalLoadedUnits() + " of " + load.getTotalPlannedUnits() + " units"
                        : "Short-load variance detected: loaded " + load.getTotalLoadedUnits() + " of " + load.getTotalPlannedUnits())
                .build());

        return checks;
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