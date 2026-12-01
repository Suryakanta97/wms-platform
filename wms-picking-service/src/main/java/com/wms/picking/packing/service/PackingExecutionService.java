package com.wms.picking.packing.service;

import com.wms.common.outbox.OutboxPublisher;
import com.wms.common.tenant.TenantContext;
import com.wms.picking.cartonization.model.CartonItemAssignment;
import com.wms.picking.cartonization.model.CartonizationPlan;
import com.wms.picking.cartonization.model.PlannedCarton;
import com.wms.picking.cartonization.service.CartonizationService;
import com.wms.picking.execution.model.PickOrderSplit;
import com.wms.picking.execution.model.PickTask;
import com.wms.picking.execution.model.PickTaskLine;
import com.wms.picking.execution.repository.PickTaskRepository;
import com.wms.picking.packing.dto.CloseSealCartonRequest;
import com.wms.picking.packing.dto.OpenPackSessionRequest;
import com.wms.picking.packing.dto.OpenPackSessionRequest.PackItemInput;
import com.wms.picking.packing.dto.ScanPackItemRequest;
import com.wms.picking.packing.model.ExpectedPackItem;
import com.wms.picking.packing.model.PackOrderSession;
import com.wms.picking.packing.model.PackedCarton;
import com.wms.picking.packing.model.PackedLineDetail;
import com.wms.picking.packing.repository.PackOrderSessionRepository;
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
public class PackingExecutionService {

    private static final String OUTBOUND_PICKING_TOPIC = "wms.outbound.picking";
    private static final List<String> ACTIVE_STATUSES = List.of("QUEUED", "OPEN", "PACKING_IN_PROGRESS");

    private final PackOrderSessionRepository packRepository;
    private final CartonizationService cartonizationService;
    private final PickTaskRepository pickTaskRepository;
    private final OutboxPublisher outboxPublisher;

    /**
     * Opens a PackOrderSession for an outbound Sales Order.
     * Automatically loads pre-assigned cartons & items from Module 17 (CartonizationPlan) if present,
     * or falls back to explicit request items / wave PickTasks.
     */
    @Transactional
    public PackOrderSession openPackSession(OpenPackSessionRequest req) {
        String tenantId = TenantContext.getTenantId();
        String warehouseId = requireWarehouseId();

        Optional<PackOrderSession> existingActive = packRepository
                .findFirstByTenantIdAndWarehouseIdAndOrderNumberAndStatusInOrderByCreatedAtDesc(
                        tenantId, warehouseId, req.getOrderNumber(), ACTIVE_STATUSES);
        if (existingActive.isPresent()) {
            PackOrderSession active = existingActive.get();
            if ("QUEUED".equals(active.getStatus()) && req.getOperatorId() != null) {
                active.setStatus("OPEN");
                active.setAssignedOperatorId(req.getOperatorId());
                active.setPackStationCode(req.getPackStationCode());
                active.setStartedAt(Instant.now());
                return packRepository.save(active);
            }
            return active;
        }

        Optional<CartonizationPlan> activePlanOpt = cartonizationService.findActivePlanForOrder(req.getOrderNumber());

        Map<String, ExpectedPackItem> expectedMap = new LinkedHashMap<>();
        List<PackedCarton> initialCartons = new ArrayList<>();
        String linkedPlanNumber = null;
        String resolvedCustomer = req.getCustomerCode();
        String resolvedWave = req.getWaveNumber();

        if (activePlanOpt.isPresent()) {
            CartonizationPlan plan = activePlanOpt.get();
            linkedPlanNumber = plan.getPlanNumber();
            if (resolvedCustomer == null || resolvedCustomer.isBlank()) {
                resolvedCustomer = plan.getCustomerCode();
            }
            if (resolvedWave == null || resolvedWave.isBlank()) {
                resolvedWave = plan.getWaveNumber();
            }

            for (PlannedCarton pc : plan.getPlannedCartons()) {
                initialCartons.add(PackedCarton.builder()
                        .cartonSequence(pc.getCartonSequence())
                        .cartonLpn(pc.getPreAssignedCartonLpn())
                        .sscc18Barcode(generateSscc18())
                        .cartonCode(pc.getCartonCode())
                        .containerCategory(pc.getContainerCategory())
                        .shipInOwnContainer(pc.isShipInOwnContainer())
                        .lengthCm(pc.getInnerLengthCm())
                        .widthCm(pc.getInnerWidthCm())
                        .heightCm(pc.getInnerHeightCm())
                        .tareWeightKg(pc.getTareWeightKg() != null ? pc.getTareWeightKg() : 0.0)
                        .netItemsWeightKg(0.0)
                        .estimatedGrossWeightKg(pc.getEstimatedGrossWeightKg() != null ? pc.getEstimatedGrossWeightKg() : 0.0)
                        .status("OPEN")
                        .packedItems(new ArrayList<>())
                        .build());

                for (CartonItemAssignment item : pc.getItems()) {
                    String key = item.getOrderLineNumber() + "|" + item.getSkuCode() + "|" + normalizeLot(item.getLotNumber());
                    ExpectedPackItem exp = expectedMap.get(key);
                    if (exp == null) {
                        expectedMap.put(key, ExpectedPackItem.builder()
                                .orderLineNumber(item.getOrderLineNumber())
                                .skuCode(item.getSkuCode())
                                .skuDescription(item.getSkuDescription())
                                .uom(item.getUom())
                                .lotNumber(normalizeLot(item.getLotNumber()))
                                .unitWeightKg(item.getUnitWeightKg() != null ? item.getUnitWeightKg() : 0.5)
                                .expectedQty(item.getQuantity())
                                .packedQty(0.0)
                                .itemStatus("PENDING")
                                .build());
                    } else {
                        exp.setExpectedQty(Math.round((exp.getExpectedQty() + item.getQuantity()) * 1000.0) / 1000.0);
                    }
                }
            }
            cartonizationService.markPlanAppliedToPacking(plan.getPlanNumber());
        } else if (req.getItems() != null && !req.getItems().isEmpty()) {
            int lineSeq = 1;
            for (PackItemInput input : req.getItems()) {
                int lineNo = input.getOrderLineNumber() != null ? input.getOrderLineNumber() : lineSeq++;
                String key = lineNo + "|" + input.getSkuCode() + "|" + normalizeLot(input.getLotNumber());
                expectedMap.put(key, ExpectedPackItem.builder()
                        .orderLineNumber(lineNo)
                        .skuCode(input.getSkuCode())
                        .skuDescription(input.getSkuDescription())
                        .uom(input.getUom() != null ? input.getUom() : "EACH")
                        .lotNumber(normalizeLot(input.getLotNumber()))
                        .unitWeightKg(input.getUnitWeightKg() != null ? input.getUnitWeightKg() : 0.5)
                        .expectedQty(input.getExpectedQty())
                        .packedQty(0.0)
                        .itemStatus("PENDING")
                        .build());
            }
        } else if (resolvedWave != null && !resolvedWave.isBlank()) {
            populateExpectedFromWavePickTasks(tenantId, warehouseId, resolvedWave, req.getOrderNumber(), expectedMap);
        }

        if (expectedMap.isEmpty()) {
            throw new IllegalStateException(
                    "No packable items resolved for order " + req.getOrderNumber()
                            + ". Run Cartonization (Module 17) or supply items in request.");
        }

        String sessionNumber = (req.getSessionNumber() != null && !req.getSessionNumber().isBlank())
                ? req.getSessionNumber()
                : "PCKS-" + UUID.randomUUID().toString().substring(0, 8).toUpperCase();

        packRepository.findByTenantIdAndWarehouseIdAndSessionNumber(tenantId, warehouseId, sessionNumber)
                .ifPresent(existing -> {
                    throw new IllegalArgumentException("Pack session already exists: " + sessionNumber);
                });

        double totalExpected = expectedMap.values().stream()
                .mapToDouble(ExpectedPackItem::getExpectedQty)
                .sum();

        PackOrderSession session = new PackOrderSession();
        session.setTenantId(tenantId);
        session.setWarehouseId(warehouseId);
        session.setSessionNumber(sessionNumber);
        session.setOrderNumber(req.getOrderNumber());
        session.setWaveNumber(resolvedWave);
        session.setSortSessionNumber(req.getSortSessionNumber());
        session.setCartonizationPlanNumber(linkedPlanNumber);
        session.setCustomerCode(resolvedCustomer);
        session.setOwnerCustomerCode(req.getOwnerCustomerCode());
        session.setPackStationCode(req.getPackStationCode() != null ? req.getPackStationCode() : "PACK-STN-01");
        session.setStagingDockCode(req.getStagingDockCode() != null ? req.getStagingDockCode() : "STAGE-OUT-01");
        session.setCarrierCode(req.getCarrierCode());
        session.setPriority(req.getPriority() != null ? req.getPriority().toUpperCase() : "NORMAL");
        session.setTotalExpectedUnits(Math.round(totalExpected * 1000.0) / 1000.0);
        session.setTotalPackedUnits(0.0);
        session.setTotalSealedCartons(0);
        session.setTotalActualGrossWeightKg(0.0);
        session.setExpectedItems(new ArrayList<>(expectedMap.values()));
        session.setCartons(initialCartons);
        session.setAssignedOperatorId(req.getOperatorId());
        session.setStartedAt(req.getOperatorId() != null ? Instant.now() : null);
        session.setStatus(req.getOperatorId() != null ? "OPEN" : "QUEUED");
        session.setCustomAttributes(req.getCustomAttributes());

        return packRepository.save(session);
    }

    /**
     * Bench / RF Barcode Scan Verification:
     * Scans item SKU (and optional lot/serials) into an OPEN shipping carton LPN, preventing over-packing.
     */
    @Transactional
    public PackOrderSession scanAndPackItem(String sessionNumber, ScanPackItemRequest req) {
        PackOrderSession session = getBySessionNumber(sessionNumber);
        if ("PACKED_AND_SEALED".equals(session.getStatus()) || "CANCELLED".equals(session.getStatus())) {
            throw new IllegalStateException("Pack session is closed with status: " + session.getStatus());
        }

        String targetLpn = req.getCartonLpn().trim();
        String scannedSku = req.getScannedSkuCode().trim();
        String scannedLot = req.getScannedLotNumber() != null && !req.getScannedLotNumber().isBlank()
                ? req.getScannedLotNumber().trim()
                : null;

        // Find or create target OPEN shipping carton
        PackedCarton targetCarton = session.getCartons().stream()
                .filter(c -> c.getCartonLpn().equalsIgnoreCase(targetLpn))
                .findFirst()
                .orElseGet(() -> {
                    int nextSeq = session.getCartons().size() + 1;
                    PackedCarton adHoc = PackedCarton.builder()
                            .cartonSequence(nextSeq)
                            .cartonLpn(targetLpn)
                            .sscc18Barcode(generateSscc18())
                            .cartonCode(req.getCartonCode() != null && !req.getCartonCode().isBlank()
                                    ? req.getCartonCode()
                                    : "AD_HOC_CARTON")
                            .containerCategory(req.getContainerCategory() != null && !req.getContainerCategory().isBlank()
                                    ? req.getContainerCategory().toUpperCase()
                                    : "CORRUGATED_BOX")
                            .shipInOwnContainer(false)
                            .tareWeightKg(req.getTareWeightKg() != null ? req.getTareWeightKg() : 0.5)
                            .netItemsWeightKg(0.0)
                            .estimatedGrossWeightKg(req.getTareWeightKg() != null ? req.getTareWeightKg() : 0.5)
                            .status("OPEN")
                            .packedItems(new ArrayList<>())
                            .build();
                    session.getCartons().add(adHoc);
                    return adHoc;
                });

        if ("CLOSED_AND_SEALED".equals(targetCarton.getStatus())) {
            throw new IllegalStateException(
                    "Carton " + targetLpn + " is already CLOSED_AND_SEALED. Reopen it or scan a new carton LPN.");
        }

        // Match eligible ExpectedPackItems for scannedSku (+ optional lotNumber)
        List<ExpectedPackItem> matchingExpected = session.getExpectedItems().stream()
                .filter(e -> !"PACKED".equals(e.getItemStatus()))
                .filter(e -> e.getSkuCode().equalsIgnoreCase(scannedSku))
                .filter(e -> scannedLot == null || "NONE".equalsIgnoreCase(e.getLotNumber())
                        || scannedLot.equalsIgnoreCase(e.getLotNumber()))
                .toList();

        if (matchingExpected.isEmpty()) {
            throw new IllegalArgumentException(String.format(
                    "Item scan rejected: SKU %s (lot=%s) is either not on order %s or is already 100%% packed",
                    scannedSku, scannedLot != null ? scannedLot : "ANY", session.getOrderNumber()
            ));
        }

        double totalRemainingForSku = matchingExpected.stream()
                .mapToDouble(ExpectedPackItem::getRemainingToPackQty)
                .sum();

        if (req.getQuantity() > totalRemainingForSku + 0.001) {
            throw new IllegalArgumentException(String.format(
                    "Over-pack blocked: scanned %.2f exceeds remaining unpacked quantity %.2f for SKU %s",
                    req.getQuantity(), totalRemainingForSku, scannedSku
            ));
        }

        double remainingToApply = req.getQuantity();
        Instant now = Instant.now();

        for (ExpectedPackItem exp : matchingExpected) {
            if (remainingToApply <= 0.001) {
                break;
            }
            double openOnLine = exp.getRemainingToPackQty();
            double packNow = Math.min(remainingToApply, openOnLine);

            exp.setPackedQty(Math.round((exp.getPackedQty() + packNow) * 1000.0) / 1000.0);
            exp.setItemStatus(exp.getRemainingToPackQty() <= 0.001 ? "PACKED" : "PARTIALLY_PACKED");

            double unitWt = exp.getUnitWeightKg() != null ? exp.getUnitWeightKg() : 0.5;
            double addedWeight = Math.round((packNow * unitWt) * 1000.0) / 1000.0;

            targetCarton.getPackedItems().add(PackedLineDetail.builder()
                    .orderLineNumber(exp.getOrderLineNumber())
                    .skuCode(exp.getSkuCode())
                    .skuDescription(exp.getSkuDescription())
                    .uom(exp.getUom())
                    .lotNumber(exp.getLotNumber())
                    .packedQty(packNow)
                    .lineWeightKg(addedWeight)
                    .serialNumbers(req.getScannedSerialNumbers() != null ? req.getScannedSerialNumbers() : List.of())
                    .sourceToteLpn(req.getSourceToteLpn())
                    .packedByOperatorId(req.getOperatorId())
                    .packedAt(now)
                    .build());

            targetCarton.setNetItemsWeightKg(Math.round((targetCarton.getNetItemsWeightKg() + addedWeight) * 1000.0) / 1000.0);
            remainingToApply -= packNow;
        }

        double calculatedGross = targetCarton.getTareWeightKg() + targetCarton.getNetItemsWeightKg();
        targetCarton.setEstimatedGrossWeightKg(Math.round(calculatedGross * 1000.0) / 1000.0);

        if (session.getStartedAt() == null) {
            session.setStartedAt(now);
        }
        session.setAssignedOperatorId(req.getOperatorId());
        session.setStatus("PACKING_IN_PROGRESS");

        double totalPacked = session.getExpectedItems().stream()
                .mapToDouble(e -> e.getPackedQty() != null ? e.getPackedQty() : 0.0)
                .sum();
        session.setTotalPackedUnits(Math.round(totalPacked * 1000.0) / 1000.0);

        return packRepository.save(session);
    }

    /**
     * Weighs, closes, and seals an individual shipping carton.
     * Validates scale weight against calculated gross weight and emits CARTON_SEALED
     * so Module 19 (Label Management) can print the ZPL Shipping / SSCC Carton Label immediately.
     */
    @Transactional
    public PackOrderSession closeAndSealCarton(String sessionNumber, CloseSealCartonRequest req) {
        String tenantId = TenantContext.getTenantId();
        String warehouseId = requireWarehouseId();

        PackOrderSession session = getBySessionNumber(sessionNumber);
        PackedCarton carton = session.getCartons().stream()
                .filter(c -> c.getCartonLpn().equalsIgnoreCase(req.getCartonLpn().trim()))
                .findFirst()
                .orElseThrow(() -> new IllegalArgumentException(
                        "Carton LPN " + req.getCartonLpn() + " not found in pack session " + sessionNumber));

        if ("CLOSED_AND_SEALED".equals(carton.getStatus())) {
            throw new IllegalStateException("Carton " + carton.getCartonLpn() + " is already sealed");
        }
        if (carton.getPackedItems() == null || carton.getPackedItems().isEmpty()) {
            throw new IllegalStateException("Cannot seal an empty carton: " + carton.getCartonLpn());
        }

        double calculatedGross = carton.getTareWeightKg() + carton.getNetItemsWeightKg();
        double scaleWeight = req.getActualScaleGrossWeightKg() != null
                ? req.getActualScaleGrossWeightKg()
                : Math.round(calculatedGross * 1000.0) / 1000.0;

        double variancePct = 0.0;
        if (calculatedGross > 0.0) {
            variancePct = Math.abs(scaleWeight - calculatedGross) / calculatedGross * 100.0;
        }
        variancePct = Math.round(variancePct * 100.0) / 100.0;

        double maxVariance = req.getMaxAllowedWeightVariancePct() != null ? req.getMaxAllowedWeightVariancePct() : 5.0;
        if (variancePct > maxVariance && !req.isSupervisorWeightOverride()) {
            throw new IllegalStateException(String.format(
                    "Scale weight check failed for carton %s: actual %.2f kg vs expected %.2f kg (variance %.2f%% > %.1f%%)",
                    carton.getCartonLpn(), scaleWeight, calculatedGross, variancePct, maxVariance
            ));
        }

        String sealNo = (req.getSealNumber() != null && !req.getSealNumber().isBlank())
                ? req.getSealNumber().trim()
                : "SEAL-" + UUID.randomUUID().toString().substring(0, 8).toUpperCase();

        carton.setActualScaleGrossWeightKg(scaleWeight);
        carton.setWeightVariancePct(variancePct);
        carton.setSealNumber(sealNo);
        carton.setStatus("CLOSED_AND_SEALED");
        carton.setClosedByOperatorId(req.getOperatorId());
        carton.setClosedAt(Instant.now());

        recalculateSessionCartonTotals(session);
        PackOrderSession saved = packRepository.save(session);

        outboxPublisher.recordEvent(
                tenantId,
                "PackedCarton",
                saved.getId() + ":" + carton.getCartonLpn(),
                "CARTON_SEALED",
                OUTBOUND_PICKING_TOPIC,
                Map.ofEntries(
                        Map.entry("tenantId", tenantId),
                        Map.entry("warehouseId", warehouseId),
                        Map.entry("sessionNumber", saved.getSessionNumber()),
                        Map.entry("orderNumber", saved.getOrderNumber()),
                        Map.entry("waveNumber", String.valueOf(saved.getWaveNumber())),
                        Map.entry("customerCode", String.valueOf(saved.getCustomerCode())),
                        Map.entry("carrierCode", String.valueOf(saved.getCarrierCode())),
                        Map.entry("stagingDockCode", String.valueOf(saved.getStagingDockCode())),
                        Map.entry("cartonSequence", carton.getCartonSequence()),
                        Map.entry("cartonLpn", carton.getCartonLpn()),
                        Map.entry("sscc18Barcode", carton.getSscc18Barcode()),
                        Map.entry("cartonCode", carton.getCartonCode()),
                        Map.entry("sealNumber", carton.getSealNumber()),
                        Map.entry("grossWeightKg", carton.getActualScaleGrossWeightKg()),
                        Map.entry("sealedBy", req.getOperatorId())
                )
        );
        return saved;
    }

    /**
     * Reopens a sealed carton if a last-minute item correction is needed before shipment dispatch.
     */
    @Transactional
    public PackOrderSession reopenCarton(String sessionNumber, String cartonLpn, String operatorId) {
        PackOrderSession session = getBySessionNumber(sessionNumber);
        if ("PACKED_AND_SEALED".equals(session.getStatus())) {
            throw new IllegalStateException("Cannot reopen carton after entire pack session is finalized");
        }

        PackedCarton carton = session.getCartons().stream()
                .filter(c -> c.getCartonLpn().equalsIgnoreCase(cartonLpn.trim()))
                .findFirst()
                .orElseThrow(() -> new IllegalArgumentException("Carton LPN not found: " + cartonLpn));

        carton.setStatus("REOPENED");
        carton.setSealNumber(null);
        carton.setClosedAt(null);
        recalculateSessionCartonTotals(session);
        return packRepository.save(session);
    }

    /**
     * Finalizes the PackOrderSession once 100% of items are packed and all cartons are CLOSED_AND_SEALED.
     * Assigns Box "1 of N" totals and emits ORDER_PACKED for Module 19 (Labels) & Module 20 (Staging).
     */
    @Transactional
    public PackOrderSession completePackSession(String sessionNumber, String operatorId) {
        String tenantId = TenantContext.getTenantId();
        String warehouseId = requireWarehouseId();

        PackOrderSession session = getBySessionNumber(sessionNumber);
        if ("PACKED_AND_SEALED".equals(session.getStatus())) {
            return session;
        }

        List<ExpectedPackItem> unpacked = session.getExpectedItems().stream()
                .filter(e -> !"PACKED".equals(e.getItemStatus()))
                .toList();
        if (!unpacked.isEmpty()) {
            ExpectedPackItem first = unpacked.getFirst();
            throw new IllegalStateException(String.format(
                    "Cannot complete pack session: SKU %s still has %.2f unpacked units",
                    first.getSkuCode(), first.getRemainingToPackQty()
            ));
        }

        // Remove any unused empty pre-planned cartons; ensure all non-empty cartons are CLOSED_AND_SEALED
        session.getCartons().removeIf(c -> c.getPackedItems() == null || c.getPackedItems().isEmpty());

        boolean anyUnsealed = session.getCartons().stream()
                .anyMatch(c -> !"CLOSED_AND_SEALED".equals(c.getStatus()));
        if (anyUnsealed || session.getCartons().isEmpty()) {
            throw new IllegalStateException("All non-empty cartons must be CLOSED_AND_SEALED before completing packing");
        }

        int totalCartons = session.getCartons().size();
        for (int i = 0; i < totalCartons; i++) {
            PackedCarton c = session.getCartons().get(i);
            c.setCartonSequence(i + 1);
            c.setTotalCartonsInOrder(totalCartons);
        }

        recalculateSessionCartonTotals(session);
        session.setAssignedOperatorId(operatorId);
        session.setCompletedAt(Instant.now());
        session.setStatus("PACKED_AND_SEALED");

        PackOrderSession saved = packRepository.save(session);

        List<String> sealedCartonLpns = saved.getCartons().stream()
                .map(PackedCarton::getCartonLpn)
                .toList();

        outboxPublisher.recordEvent(
                tenantId,
                "PackOrderSession",
                saved.getId(),
                "ORDER_PACKED",
                OUTBOUND_PICKING_TOPIC,
                Map.ofEntries(
                        Map.entry("tenantId", tenantId),
                        Map.entry("warehouseId", warehouseId),
                        Map.entry("sessionNumber", saved.getSessionNumber()),
                        Map.entry("orderNumber", saved.getOrderNumber()),
                        Map.entry("waveNumber", String.valueOf(saved.getWaveNumber())),
                        Map.entry("customerCode", String.valueOf(saved.getCustomerCode())),
                        Map.entry("carrierCode", String.valueOf(saved.getCarrierCode())),
                        Map.entry("stagingDockCode", String.valueOf(saved.getStagingDockCode())),
                        Map.entry("totalCartons", saved.getTotalSealedCartons()),
                        Map.entry("cartonLpns", sealedCartonLpns),
                        Map.entry("totalGrossWeightKg", saved.getTotalActualGrossWeightKg()),
                        Map.entry("packedBy", operatorId)
                )
        );
        return saved;
    }

    public PackOrderSession getBySessionNumber(String sessionNumber) {
        String tenantId = TenantContext.getTenantId();
        String warehouseId = requireWarehouseId();
        return packRepository.findByTenantIdAndWarehouseIdAndSessionNumber(tenantId, warehouseId, sessionNumber)
                .orElseThrow(() -> new IllegalArgumentException("Pack session not found: " + sessionNumber));
    }

    public List<PackOrderSession> listSessions(String status, String packStationCode) {
        String tenantId = TenantContext.getTenantId();
        String warehouseId = requireWarehouseId();
        if (packStationCode != null && !packStationCode.isBlank()) {
            return packRepository.findByTenantIdAndWarehouseIdAndPackStationCodeAndStatusIn(
                    tenantId, warehouseId, packStationCode, ACTIVE_STATUSES);
        }
        if (status != null && !status.isBlank()) {
            return packRepository.findByTenantIdAndWarehouseIdAndStatus(tenantId, warehouseId, status.toUpperCase());
        }
        return packRepository.findByTenantIdAndWarehouseId(tenantId, warehouseId);
    }

    // --- Helpers ---

    private void populateExpectedFromWavePickTasks(
            String tenantId, String warehouseId, String waveNumber, String orderNumber,
            Map<String, ExpectedPackItem> expectedMap) {

        List<PickTask> waveTasks = pickTaskRepository
                .findByTenantIdAndWarehouseIdAndWaveNumber(tenantId, warehouseId, waveNumber);

        for (PickTask task : waveTasks) {
            if ("CANCELLED".equals(task.getStatus())) {
                continue;
            }
            for (PickTaskLine line : task.getLines()) {
                if (line.getOrderSplits() != null && !line.getOrderSplits().isEmpty()) {
                    for (PickOrderSplit split : line.getOrderSplits()) {
                        if (orderNumber.equalsIgnoreCase(split.getOrderNumber())) {
                            double qty = (split.getPickedQty() != null && split.getPickedQty() > 0.0)
                                    ? split.getPickedQty()
                                    : split.getRequiredQty();
                            addExpectedItem(expectedMap, split.getOrderLineNumber(), line.getSkuCode(),
                                    line.getUom(), line.getLotNumber(), qty);
                        }
                    }
                } else if (orderNumber.equalsIgnoreCase(line.getOrderNumber())) {
                    double qty = (line.getPickedQty() != null && line.getPickedQty() > 0.0)
                            ? line.getPickedQty()
                            : line.getTargetQty();
                    addExpectedItem(expectedMap, line.getOrderLineNumber(), line.getSkuCode(),
                            line.getUom(), line.getLotNumber(), qty);
                }
            }
        }
    }

    private void addExpectedItem(
            Map<String, ExpectedPackItem> expectedMap,
            Integer orderLineNumber,
            String skuCode,
            String uom,
            String lotNumber,
            double qty) {

        if (qty <= 0.0) return;
        int lineNo = orderLineNumber != null ? orderLineNumber : 1;
        String normLot = normalizeLot(lotNumber);
        String key = lineNo + "|" + skuCode + "|" + normLot;

        ExpectedPackItem existing = expectedMap.get(key);
        if (existing == null) {
            expectedMap.put(key, ExpectedPackItem.builder()
                    .orderLineNumber(lineNo)
                    .skuCode(skuCode)
                    .uom(uom != null ? uom : "EACH")
                    .lotNumber(normLot)
                    .unitWeightKg(0.5)
                    .expectedQty(qty)
                    .packedQty(0.0)
                    .itemStatus("PENDING")
                    .build());
        } else {
            existing.setExpectedQty(Math.round((existing.getExpectedQty() + qty) * 1000.0) / 1000.0);
        }
    }

    private void recalculateSessionCartonTotals(PackOrderSession session) {
        int sealedCount = (int) session.getCartons().stream()
                .filter(c -> "CLOSED_AND_SEALED".equals(c.getStatus()))
                .count();
        double grossWt = session.getCartons().stream()
                .filter(c -> "CLOSED_AND_SEALED".equals(c.getStatus()))
                .mapToDouble(c -> c.getActualScaleGrossWeightKg() != null
                        ? c.getActualScaleGrossWeightKg()
                        : (c.getEstimatedGrossWeightKg() != null ? c.getEstimatedGrossWeightKg() : 0.0))
                .sum();
        session.setTotalSealedCartons(sealedCount);
        session.setTotalActualGrossWeightKg(Math.round(grossWt * 1000.0) / 1000.0);
    }

    private String generateSscc18() {
        long randomDigits = Math.abs(UUID.randomUUID().getMostSignificantBits()) % 100_000_000_000_000L;
        return String.format("001890123%011d", randomDigits).substring(0, 18);
    }

    private String normalizeLot(String lot) {
        return (lot == null || lot.isBlank() || "null".equalsIgnoreCase(lot)) ? "NONE" : lot.trim();
    }

    private String requireWarehouseId() {
        String wh = TenantContext.getWarehouseId();
        if (wh == null || wh.isBlank()) {
            throw new IllegalArgumentException("X-Warehouse-Id header is required");
        }
        return wh;
    }
}