package com.wms.picking.execution.service;

import com.wms.common.outbox.OutboxPublisher;
import com.wms.common.tenant.TenantContext;
import com.wms.picking.execution.client.CatalogLocationClient;
import com.wms.picking.execution.client.CatalogLocationClient.LocationMeta;
import com.wms.picking.execution.dto.ConfirmPickLineRequest;
import com.wms.picking.execution.dto.GeneratePickTasksRequest;
import com.wms.picking.execution.dto.PickAllocationInput;
import com.wms.picking.execution.model.PickOrderSplit;
import com.wms.picking.execution.model.PickTask;
import com.wms.picking.execution.model.PickTaskLine;
import com.wms.picking.execution.repository.PickTaskRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.stream.Collectors;

@Service
@RequiredArgsConstructor
public class PickingExecutionService {

    private static final String OUTBOUND_PICKING_TOPIC = "wms.outbound.picking";

    private final PickTaskRepository pickTaskRepository;
    private final CatalogLocationClient catalogLocationClient;
    private final OutboxPublisher outboxPublisher;

    /**
     * Generates directed PickTasks for a released wave according to pickMode:
     * - PIECE_PICK / CASE_PICK / PALLET_PICK: one discrete task per Sales Order
     * - BATCH_PICK: consolidates identical (locationCode + lpn + skuCode + lotNumber) across orders
     * - ZONE_PICK: partitions wave lines by warehouse zoneCode so zone pickers work in parallel
     * - CLUSTER_PICK: groups orders onto numbered cart slots (SLOT-01, SLOT-02, ...) in one serpentine pass
     */
    @Transactional
    public List<PickTask> generatePickTasks(GeneratePickTasksRequest req) {
        String tenantId = TenantContext.getTenantId();
        String warehouseId = requireWarehouseId();

        List<PickTask> existingForWave = pickTaskRepository
                .findByTenantIdAndWarehouseIdAndWaveNumber(tenantId, warehouseId, req.getWaveNumber());
        if (!existingForWave.isEmpty()) {
            return existingForWave;
        }

        String normalizedMode = normalizePickMode(req.getPickMode());
        Map<String, LocationMeta> locationMetaMap = catalogLocationClient.loadLocationMetadata(tenantId, warehouseId);

        List<PickTask> generatedTasks = switch (normalizedMode) {
            case "BATCH_PICK" -> buildBatchPickTasks(tenantId, warehouseId, req, locationMetaMap);
            case "ZONE_PICK" -> buildZonePickTasks(tenantId, warehouseId, req, locationMetaMap);
            case "CLUSTER_PICK" -> buildClusterPickTasks(tenantId, warehouseId, req, locationMetaMap);
            case "PALLET_PICK" -> buildDiscretePickTasks(tenantId, warehouseId, req, locationMetaMap, "PALLET_PICK", "FULL_PALLET");
            case "CASE_PICK" -> buildDiscretePickTasks(tenantId, warehouseId, req, locationMetaMap, "CASE_PICK", "CASE");
            default -> buildDiscretePickTasks(tenantId, warehouseId, req, locationMetaMap, "PIECE_PICK", "PIECE");
        };

        List<PickTask> savedTasks = pickTaskRepository.saveAll(generatedTasks);

        outboxPublisher.recordEvent(
                tenantId,
                "PickWave",
                req.getWaveNumber(),
                "PICK_TASKS_GENERATED",
                OUTBOUND_PICKING_TOPIC,
                Map.ofEntries(
                        Map.entry("tenantId", tenantId),
                        Map.entry("warehouseId", warehouseId),
                        Map.entry("waveNumber", req.getWaveNumber()),
                        Map.entry("pickMode", normalizedMode),
                        Map.entry("taskCount", savedTasks.size())
                )
        );
        return savedTasks;
    }

    @Transactional
    public PickTask assignTask(String pickTaskNumber, String operatorId, String cartOrEquipmentId) {
        PickTask task = getByPickTaskNumber(pickTaskNumber);
        if (!"PENDING".equals(task.getStatus()) && !"ASSIGNED".equals(task.getStatus())) {
            throw new IllegalStateException("Cannot assign pick task in status: " + task.getStatus());
        }
        task.setAssignedOperatorId(operatorId);
        if (cartOrEquipmentId != null && !cartOrEquipmentId.isBlank()) {
            task.setCartOrEquipmentId(cartOrEquipmentId);
        }
        task.setAssignedAt(Instant.now());
        task.setStatus("ASSIGNED");
        return pickTaskRepository.save(task);
    }

    @Transactional
    public PickTask startTask(String pickTaskNumber, String operatorId) {
        PickTask task = getByPickTaskNumber(pickTaskNumber);
        if (!"PENDING".equals(task.getStatus()) && !"ASSIGNED".equals(task.getStatus())) {
            throw new IllegalStateException("Cannot start pick task in status: " + task.getStatus());
        }
        task.setAssignedOperatorId(operatorId);
        if (task.getAssignedAt() == null) {
            task.setAssignedAt(Instant.now());
        }
        task.setStartedAt(Instant.now());
        task.setStatus("IN_PROGRESS");
        return pickTaskRepository.save(task);
    }

    /**
     * RF Handheld barcode scan confirmation for an individual pick line.
     * Validates location, LPN, and SKU scans, handles short-picks, and auto-completes the task when all lines finish.
     */
    @Transactional
    public PickTask confirmPickLine(String pickTaskNumber, ConfirmPickLineRequest req) {
        String tenantId = TenantContext.getTenantId();
        String warehouseId = requireWarehouseId();

        PickTask task = getByPickTaskNumber(pickTaskNumber);
        if ("COMPLETED".equals(task.getStatus()) || "SHORT_PICKED".equals(task.getStatus()) || "CANCELLED".equals(task.getStatus())) {
            throw new IllegalStateException("Pick task is already closed with status: " + task.getStatus());
        }

        PickTaskLine line = task.getLines().stream()
                .filter(l -> l.getTaskLineNumber().equals(req.getTaskLineNumber()))
                .findFirst()
                .orElseThrow(() -> new IllegalArgumentException(
                        "Task line " + req.getTaskLineNumber() + " not found on " + pickTaskNumber));

        if (!"PENDING".equals(line.getLineStatus())) {
            throw new IllegalStateException("Pick line " + req.getTaskLineNumber() + " is already " + line.getLineStatus());
        }

        // RF Scan Verification
        if (!line.getLocationCode().equalsIgnoreCase(req.getScannedLocationCode().trim())) {
            throw new IllegalArgumentException(String.format(
                    "Bin scan mismatch: expected %s but scanned %s",
                    line.getLocationCode(), req.getScannedLocationCode()
            ));
        }
        if (!line.getLpn().equalsIgnoreCase(req.getScannedLpn().trim())) {
            throw new IllegalArgumentException(String.format(
                    "LPN scan mismatch: expected %s but scanned %s",
                    line.getLpn(), req.getScannedLpn()
            ));
        }
        if (!line.getSkuCode().equalsIgnoreCase(req.getScannedSkuCode().trim())) {
            throw new IllegalArgumentException(String.format(
                    "SKU scan mismatch: expected %s but scanned %s",
                    line.getSkuCode(), req.getScannedSkuCode()
            ));
        }

        if (req.getPickedQty() > line.getTargetQty() + 0.001) {
            throw new IllegalArgumentException(String.format(
                    "Over-pick blocked: pickedQty %.2f exceeds targetQty %.2f",
                    req.getPickedQty(), line.getTargetQty()
            ));
        }

        double shortQty = Math.max(0.0, Math.round((line.getTargetQty() - req.getPickedQty()) * 1000.0) / 1000.0);
        if (shortQty > 0.001 && (req.getShortPickReason() == null || req.getShortPickReason().isBlank())) {
            throw new IllegalArgumentException("shortPickReason is required when pickedQty is less than targetQty");
        }

        String toteBarcode = (req.getTargetToteOrLpn() != null && !req.getTargetToteOrLpn().isBlank())
                ? req.getTargetToteOrLpn().trim()
                : "TOTE-" + task.getPickTaskNumber();

        line.setPickedQty(req.getPickedQty());
        line.setShortPickedQty(shortQty);
        line.setTargetToteOrLpn(toteBarcode);
        line.setShortPickReason(shortQty > 0.001 ? req.getShortPickReason() : null);
        line.setLineStatus(shortQty > 0.001 ? "SHORT_PICKED" : "PICKED");
        line.setPickedAt(Instant.now());

        // Distribute picked quantity across order splits (for BATCH_PICK / CLUSTER_PICK traceability)
        if (line.getOrderSplits() != null && !line.getOrderSplits().isEmpty()) {
            double remainingToDistribute = req.getPickedQty();
            for (PickOrderSplit split : line.getOrderSplits()) {
                double allocForSplit = Math.min(remainingToDistribute, split.getRequiredQty());
                split.setPickedQty(allocForSplit);
                remainingToDistribute = Math.max(0.0, remainingToDistribute - allocForSplit);
            }
        }

        task.setAssignedOperatorId(req.getOperatorId());
        if (task.getStartedAt() == null) {
            task.setStartedAt(Instant.now());
        }
        task.setStatus("IN_PROGRESS");

        if (shortQty > 0.001) {
            outboxPublisher.recordEvent(
                    tenantId,
                    "PickTask",
                    task.getId(),
                    "SHORT_PICK_DETECTED",
                    OUTBOUND_PICKING_TOPIC,
                    Map.ofEntries(
                            Map.entry("tenantId", tenantId),
                            Map.entry("warehouseId", warehouseId),
                            Map.entry("pickTaskNumber", task.getPickTaskNumber()),
                            Map.entry("waveNumber", String.valueOf(task.getWaveNumber())),
                            Map.entry("orderNumber", String.valueOf(line.getOrderNumber())),
                            Map.entry("locationCode", line.getLocationCode()),
                            Map.entry("lpn", line.getLpn()),
                            Map.entry("skuCode", line.getSkuCode()),
                            Map.entry("shortPickedQty", shortQty),
                            Map.entry("reason", req.getShortPickReason())
                    )
            );
        }

        boolean allLinesClosed = task.getLines().stream()
                .noneMatch(l -> "PENDING".equals(l.getLineStatus()));

        if (allLinesClosed) {
            boolean anyShort = task.getLines().stream()
                    .anyMatch(l -> "SHORT_PICKED".equals(l.getLineStatus()));
            task.setStatus(anyShort ? "SHORT_PICKED" : "COMPLETED");
            task.setCompletedAt(Instant.now());
        }

        PickTask saved = pickTaskRepository.save(task);

        if (allLinesClosed) {
            double totalPicked = saved.getLines().stream()
                    .mapToDouble(l -> l.getPickedQty() != null ? l.getPickedQty() : 0.0)
                    .sum();

            outboxPublisher.recordEvent(
                    tenantId,
                    "PickTask",
                    saved.getId(),
                    "PICK_TASK_COMPLETED",
                    OUTBOUND_PICKING_TOPIC,
                    Map.ofEntries(
                            Map.entry("tenantId", tenantId),
                            Map.entry("warehouseId", warehouseId),
                            Map.entry("pickTaskNumber", saved.getPickTaskNumber()),
                            Map.entry("pickMode", saved.getPickMode()),
                            Map.entry("waveNumber", String.valueOf(saved.getWaveNumber())),
                            Map.entry("orderNumber", String.valueOf(saved.getOrderNumber())),
                            Map.entry("requiresSorting", saved.isRequiresSorting()),
                            Map.entry("stagingOrPackLocationCode", saved.getStagingOrPackLocationCode()),
                            Map.entry("totalPickedQty", totalPicked),
                            Map.entry("status", saved.getStatus()),
                            Map.entry("completedBy", req.getOperatorId())
                    )
            );
        }

        return saved;
    }

    @Transactional
    public PickTask cancelTask(String pickTaskNumber, String reason) {
        PickTask task = getByPickTaskNumber(pickTaskNumber);
        if ("COMPLETED".equals(task.getStatus()) || "SHORT_PICKED".equals(task.getStatus())) {
            throw new IllegalStateException("Cannot cancel completed pick task: " + task.getStatus());
        }
        task.setStatus("CANCELLED");
        task.setCancelReason(reason != null ? reason : "Cancelled by supervisor");
        return pickTaskRepository.save(task);
    }

    public PickTask getByPickTaskNumber(String pickTaskNumber) {
        String tenantId = TenantContext.getTenantId();
        String warehouseId = requireWarehouseId();
        return pickTaskRepository.findByTenantIdAndWarehouseIdAndPickTaskNumber(tenantId, warehouseId, pickTaskNumber)
                .orElseThrow(() -> new IllegalArgumentException("Pick task not found: " + pickTaskNumber));
    }

    public List<PickTask> listTasks(String status, String waveNumber) {
        String tenantId = TenantContext.getTenantId();
        String warehouseId = requireWarehouseId();
        if (waveNumber != null && !waveNumber.isBlank()) {
            return pickTaskRepository.findByTenantIdAndWarehouseIdAndWaveNumber(tenantId, warehouseId, waveNumber);
        }
        if (status != null && !status.isBlank()) {
            return pickTaskRepository.findByTenantIdAndWarehouseIdAndStatus(tenantId, warehouseId, status.toUpperCase());
        }
        return pickTaskRepository.findByTenantIdAndWarehouseId(tenantId, warehouseId);
    }

    public List<PickTask> listOperatorQueue(String operatorId) {
        String tenantId = TenantContext.getTenantId();
        String warehouseId = requireWarehouseId();
        return pickTaskRepository.findByTenantIdAndWarehouseIdAndAssignedOperatorIdAndStatusIn(
                tenantId, warehouseId, operatorId, List.of("ASSIGNED", "IN_PROGRESS"));
    }

    // --- Pick Strategy Builders ---

    private List<PickTask> buildDiscretePickTasks(
            String tenantId, String warehouseId, GeneratePickTasksRequest req,
            Map<String, LocationMeta> metaMap, String pickMode, String defaultUnitType) {

        Map<String, List<PickAllocationInput>> byOrder = req.getAllocations().stream()
                .collect(Collectors.groupingBy(PickAllocationInput::getOrderNumber, LinkedHashMap::new, Collectors.toList()));

        List<PickTask> tasks = new ArrayList<>();
        for (Map.Entry<String, List<PickAllocationInput>> entry : byOrder.entrySet()) {
            List<PickTaskLine> lines = buildSerpentineLines(entry.getValue(), metaMap, defaultUnitType, Map.of());

            PickTask task = new PickTask();
            task.setTenantId(tenantId);
            task.setWarehouseId(warehouseId);
            task.setPickTaskNumber("PCK-" + UUID.randomUUID().toString().substring(0, 8).toUpperCase());
            task.setPickMode(pickMode);
            task.setWaveNumber(req.getWaveNumber());
            task.setOrderNumber(entry.getKey());
            task.setOwnerCustomerCode(req.getOwnerCustomerCode());
            task.setStagingOrPackLocationCode(req.getStagingOrPackLocationCode());
            task.setPriority(req.getPriority());
            task.setRequiresSorting(false);
            task.setStatus("PENDING");
            task.setLines(lines);
            task.setCustomAttributes(req.getCustomAttributes());
            tasks.add(task);
        }
        return tasks;
    }

    private List<PickTask> buildBatchPickTasks(
            String tenantId, String warehouseId, GeneratePickTasksRequest req,
            Map<String, LocationMeta> metaMap) {

        // Consolidate identical (locationCode | lpn | skuCode | lotNumber) across all orders in the wave
        Map<String, List<PickAllocationInput>> grouped = new LinkedHashMap<>();
        for (PickAllocationInput alloc : req.getAllocations()) {
            String key = alloc.getLocationCode() + "|" + alloc.getLpn() + "|" + alloc.getSkuCode() + "|"
                    + (alloc.getLotNumber() != null ? alloc.getLotNumber() : "NONE");
            grouped.computeIfAbsent(key, k -> new ArrayList<>()).add(alloc);
        }

        List<PickTaskLine> unsortedLines = new ArrayList<>();
        for (List<PickAllocationInput> group : grouped.values()) {
            PickAllocationInput sample = group.getFirst();
            LocationMeta meta = resolveLocationMeta(sample.getLocationCode(), metaMap);

            double sumQty = group.stream().mapToDouble(PickAllocationInput::getAllocatedQty).sum();
            List<PickOrderSplit> splits = group.stream()
                    .map(a -> PickOrderSplit.builder()
                            .allocationNumber(a.getAllocationNumber())
                            .orderNumber(a.getOrderNumber())
                            .orderLineNumber(a.getLineNumber())
                            .customerCode(a.getCustomerCode())
                            .requiredQty(a.getAllocatedQty())
                            .pickedQty(0.0)
                            .build())
                    .toList();

            boolean singleOrder = splits.size() == 1;
            unsortedLines.add(PickTaskLine.builder()
                    .pickSequence(meta.getPickSequence())
                    .zoneCode(meta.getZoneCode())
                    .locationCode(sample.getLocationCode())
                    .lpn(sample.getLpn())
                    .skuCode(sample.getSkuCode())
                    .uom(sample.getUom())
                    .lotNumber(sample.getLotNumber() != null ? sample.getLotNumber() : "NONE")
                    .pickUnitType(resolveUnitType(sample.getUom(), "PIECE"))
                    .orderNumber(singleOrder ? sample.getOrderNumber() : "BATCH_CONSOLIDATED")
                    .orderLineNumber(singleOrder ? sample.getLineNumber() : null)
                    .customerCode(singleOrder ? sample.getCustomerCode() : "MULTI_ORDER")
                    .orderSplits(splits)
                    .targetQty(sumQty)
                    .build());
        }

        sortAndNumberLines(unsortedLines);

        long distinctOrders = req.getAllocations().stream().map(PickAllocationInput::getOrderNumber).distinct().count();

        PickTask batchTask = new PickTask();
        batchTask.setTenantId(tenantId);
        batchTask.setWarehouseId(warehouseId);
        batchTask.setPickTaskNumber("PCK-" + UUID.randomUUID().toString().substring(0, 8).toUpperCase());
        batchTask.setPickMode("BATCH_PICK");
        batchTask.setWaveNumber(req.getWaveNumber());
        batchTask.setOrderNumber(distinctOrders == 1 ? req.getAllocations().getFirst().getOrderNumber() : "BATCH_CONSOLIDATED");
        batchTask.setOwnerCustomerCode(req.getOwnerCustomerCode());
        batchTask.setStagingOrPackLocationCode(req.getStagingOrPackLocationCode());
        batchTask.setPriority(req.getPriority());
        batchTask.setRequiresSorting(distinctOrders > 1);
        batchTask.setStatus("PENDING");
        batchTask.setLines(unsortedLines);
        batchTask.setCustomAttributes(req.getCustomAttributes());

        return List.of(batchTask);
    }

    private List<PickTask> buildZonePickTasks(
            String tenantId, String warehouseId, GeneratePickTasksRequest req,
            Map<String, LocationMeta> metaMap) {

        Map<String, List<PickAllocationInput>> byZone = req.getAllocations().stream()
                .collect(Collectors.groupingBy(
                        a -> resolveLocationMeta(a.getLocationCode(), metaMap).getZoneCode(),
                        LinkedHashMap::new,
                        Collectors.toList()
                ));

        long distinctOrders = req.getAllocations().stream().map(PickAllocationInput::getOrderNumber).distinct().count();
        List<PickTask> tasks = new ArrayList<>();

        for (Map.Entry<String, List<PickAllocationInput>> entry : byZone.entrySet()) {
            List<PickTaskLine> lines = buildSerpentineLines(entry.getValue(), metaMap, "PIECE", Map.of());

            PickTask zoneTask = new PickTask();
            zoneTask.setTenantId(tenantId);
            zoneTask.setWarehouseId(warehouseId);
            zoneTask.setPickTaskNumber("PCK-" + UUID.randomUUID().toString().substring(0, 8).toUpperCase());
            zoneTask.setPickMode("ZONE_PICK");
            zoneTask.setWaveNumber(req.getWaveNumber());
            zoneTask.setZoneCode(entry.getKey());
            zoneTask.setOrderNumber(distinctOrders == 1 ? req.getAllocations().getFirst().getOrderNumber() : "ZONE_CONSOLIDATED");
            zoneTask.setOwnerCustomerCode(req.getOwnerCustomerCode());
            zoneTask.setStagingOrPackLocationCode(req.getStagingOrPackLocationCode());
            zoneTask.setPriority(req.getPriority());
            zoneTask.setRequiresSorting(distinctOrders > 1);
            zoneTask.setStatus("PENDING");
            zoneTask.setLines(lines);
            zoneTask.setCustomAttributes(req.getCustomAttributes());
            tasks.add(zoneTask);
        }
        return tasks;
    }

    private List<PickTask> buildClusterPickTasks(
            String tenantId, String warehouseId, GeneratePickTasksRequest req,
            Map<String, LocationMeta> metaMap) {

        // Map each distinct order in the wave to a numbered cart slot: SLOT-01, SLOT-02, ...
        Map<String, String> orderToCartSlot = new LinkedHashMap<>();
        int slotIndex = 1;
        for (PickAllocationInput alloc : req.getAllocations()) {
            if (!orderToCartSlot.containsKey(alloc.getOrderNumber())) {
                orderToCartSlot.put(alloc.getOrderNumber(), String.format("SLOT-%02d", slotIndex++));
            }
        }

        List<PickTaskLine> lines = buildSerpentineLines(req.getAllocations(), metaMap, "PIECE", orderToCartSlot);

        PickTask clusterTask = new PickTask();
        clusterTask.setTenantId(tenantId);
        clusterTask.setWarehouseId(warehouseId);
        clusterTask.setPickTaskNumber("PCK-" + UUID.randomUUID().toString().substring(0, 8).toUpperCase());
        clusterTask.setPickMode("CLUSTER_PICK");
        clusterTask.setWaveNumber(req.getWaveNumber());
        clusterTask.setOrderNumber("CLUSTER_" + orderToCartSlot.size() + "_ORDERS");
        clusterTask.setOwnerCustomerCode(req.getOwnerCustomerCode());
        clusterTask.setStagingOrPackLocationCode(req.getStagingOrPackLocationCode());
        clusterTask.setPriority(req.getPriority());
        // Cluster picks are already pre-sorted into individual order slots on the cart
        clusterTask.setRequiresSorting(false);
        clusterTask.setStatus("PENDING");
        clusterTask.setLines(lines);
        clusterTask.setCustomAttributes(req.getCustomAttributes());

        return List.of(clusterTask);
    }

    private List<PickTaskLine> buildSerpentineLines(
            List<PickAllocationInput> allocations,
            Map<String, LocationMeta> metaMap,
            String defaultUnitType,
            Map<String, String> orderToCartSlot) {

        List<PickTaskLine> lines = new ArrayList<>();
        for (PickAllocationInput a : allocations) {
            LocationMeta meta = resolveLocationMeta(a.getLocationCode(), metaMap);
            String cartSlot = orderToCartSlot.get(a.getOrderNumber());

            PickOrderSplit split = PickOrderSplit.builder()
                    .allocationNumber(a.getAllocationNumber())
                    .orderNumber(a.getOrderNumber())
                    .orderLineNumber(a.getLineNumber())
                    .customerCode(a.getCustomerCode())
                    .requiredQty(a.getAllocatedQty())
                    .pickedQty(0.0)
                    .assignedCartSlot(cartSlot)
                    .build();

            lines.add(PickTaskLine.builder()
                    .pickSequence(meta.getPickSequence())
                    .zoneCode(meta.getZoneCode())
                    .locationCode(a.getLocationCode())
                    .lpn(a.getLpn())
                    .skuCode(a.getSkuCode())
                    .uom(a.getUom())
                    .lotNumber(a.getLotNumber() != null ? a.getLotNumber() : "NONE")
                    .pickUnitType(resolveUnitType(a.getUom(), defaultUnitType))
                    .orderNumber(a.getOrderNumber())
                    .orderLineNumber(a.getLineNumber())
                    .customerCode(a.getCustomerCode())
                    .assignedCartSlot(cartSlot)
                    .orderSplits(List.of(split))
                    .targetQty(a.getAllocatedQty())
                    .build());
        }
        sortAndNumberLines(lines);
        return lines;
    }

    private void sortAndNumberLines(List<PickTaskLine> lines) {
        lines.sort(Comparator
                .comparingInt((PickTaskLine l) -> l.getPickSequence() != null ? l.getPickSequence() : 9999)
                .thenComparing(PickTaskLine::getLocationCode)
                .thenComparing(PickTaskLine::getSkuCode));
        for (int i = 0; i < lines.size(); i++) {
            lines.get(i).setTaskLineNumber(i + 1);
        }
    }

    private LocationMeta resolveLocationMeta(String locationCode, Map<String, LocationMeta> metaMap) {
        LocationMeta meta = metaMap.get(locationCode);
        if (meta != null) {
            return meta;
        }
        return LocationMeta.builder()
                .locationCode(locationCode)
                .zoneCode(catalogLocationClient.deriveZoneFromLocation(locationCode))
                .pickSequence(9999)
                .build();
    }

    private String resolveUnitType(String uom, String fallback) {
        if ("PALLET".equalsIgnoreCase(uom) || "ROLL".equalsIgnoreCase(uom)) return "FULL_PALLET";
        if ("CASE".equalsIgnoreCase(uom) || "BAG".equalsIgnoreCase(uom)) return "CASE";
        return fallback;
    }

    private String normalizePickMode(String rawMode) {
        if (rawMode == null || rawMode.isBlank() || "DISCRETE_ORDER".equalsIgnoreCase(rawMode)) {
            return "PIECE_PICK";
        }
        if ("FULL_PALLET".equalsIgnoreCase(rawMode)) {
            return "PALLET_PICK";
        }
        return rawMode.trim().toUpperCase();
    }

    private String requireWarehouseId() {
        String wh = TenantContext.getWarehouseId();
        if (wh == null || wh.isBlank()) {
            throw new IllegalArgumentException("X-Warehouse-Id header is required");
        }
        return wh;
    }
}