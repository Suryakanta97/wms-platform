package com.wms.putaway.replenishment.service;

import com.wms.common.outbox.OutboxPublisher;
import com.wms.common.tenant.TenantContext;
import com.wms.putaway.replenishment.client.InventoryAndCatalogClient;
import com.wms.putaway.replenishment.client.InventoryAndCatalogClient.ReserveStockCandidate;
import com.wms.putaway.replenishment.client.InventoryAndCatalogClient.SkuReplenishmentConfig;
import com.wms.putaway.replenishment.dto.CompleteReplenishmentRequest;
import com.wms.putaway.replenishment.dto.CreateReplenishmentRequest;
import com.wms.putaway.replenishment.dto.ThresholdReplenishmentRequest;
import com.wms.putaway.replenishment.model.ReplenishmentTask;
import com.wms.putaway.replenishment.repository.ReplenishmentTaskRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;

@Service
@RequiredArgsConstructor
public class WarehouseReplenishmentService {

    private static final String INVENTORY_MOVEMENTS_TOPIC = "wms.inventory.movements";
    private static final List<String> ACTIVE_STATUSES = List.of("PENDING", "ASSIGNED", "IN_PROGRESS");

    private final ReplenishmentTaskRepository replenishmentRepository;
    private final InventoryAndCatalogClient integrationClient;
    private final OutboxPublisher outboxPublisher;

    /**
     * Evaluates a forward pick-face location against Min/Max thresholds.
     * If (currentPickFaceQty + inFlightReplenishmentQty) < minPickFaceQty, generates FEFO/FIFO
     * replenishment task(s) from reserve storage up to maxPickFaceQty.
     */
    @Transactional
    public List<ReplenishmentTask> triggerMinMaxReplenishment(ThresholdReplenishmentRequest req) {
        String tenantId = TenantContext.getTenantId();
        String warehouseId = requireWarehouseId();

        SkuReplenishmentConfig skuConfig = integrationClient.getSkuConfig(tenantId, warehouseId, req.getSkuCode());

        Double minThreshold = req.getMinPickFaceQty() != null ? req.getMinPickFaceQty() : skuConfig.getMinPickFaceQty();
        Double maxThreshold = req.getMaxPickFaceQty() != null ? req.getMaxPickFaceQty() : skuConfig.getMaxPickFaceQty();

        if (minThreshold == null || maxThreshold == null || maxThreshold < minThreshold) {
            throw new IllegalArgumentException(
                    "Valid minPickFaceQty and maxPickFaceQty must be configured on SKU Master or passed in request for SKU: "
                            + req.getSkuCode());
        }

        double currentPickQty = integrationClient.getCurrentPickFaceAvailableQty(
                tenantId, warehouseId, req.getSkuCode(), req.getDestinationPickLocationCode());

        // Account for any already-open replenishment tasks heading into the same pick bin
        double inFlightQty = replenishmentRepository
                .findByTenantIdAndWarehouseIdAndSkuCodeAndDestinationPickLocationCodeAndStatusIn(
                        tenantId, warehouseId, req.getSkuCode(), req.getDestinationPickLocationCode(), ACTIVE_STATUSES)
                .stream()
                .mapToDouble(t -> t.getRequestedQty() != null ? t.getRequestedQty() : 0.0)
                .sum();

        double projectedPickQty = currentPickQty + inFlightQty;
        if (projectedPickQty >= minThreshold) {
            return List.of(); // Pick-face stock is healthy; no replenishment needed
        }

        double neededQty = maxThreshold - projectedPickQty;
        String strategy = req.getAllocationStrategy() != null
                ? req.getAllocationStrategy().toUpperCase()
                : (skuConfig.isExpiryTracked() ? "FEFO" : "FIFO");

        List<ReserveStockCandidate> candidates = integrationClient.findReserveCandidates(
                tenantId, warehouseId, req.getSkuCode(), strategy, req.getDestinationPickLocationCode());

        if (candidates.isEmpty()) {
            throw new IllegalStateException(
                    "Pick-face below minimum for SKU " + req.getSkuCode() + ", but no reserve inventory is available");
        }

        List<ReplenishmentTask> createdTasks = new ArrayList<>();
        double remainingToSource = neededQty;

        for (ReserveStockCandidate candidate : candidates) {
            if (remainingToSource <= 0.001) {
                break;
            }
            double takeQty = Math.min(remainingToSource, candidate.getAvailableQty());

            ReplenishmentTask task = new ReplenishmentTask();
            task.setTenantId(tenantId);
            task.setWarehouseId(warehouseId);
            task.setTaskNumber("REP-" + UUID.randomUUID().toString().substring(0, 8).toUpperCase());
            task.setReplenishmentType("MIN_MAX_THRESHOLD");
            task.setTriggerReferenceNumber("MIN_MAX_EVAL");
            task.setOwnerCustomerCode(req.getOwnerCustomerCode());
            task.setSkuCode(req.getSkuCode());
            task.setSkuDescription(skuConfig.getDescription());
            task.setUom(candidate.getUom() != null ? candidate.getUom() : skuConfig.getBaseUom());
            task.setAllocationStrategy(strategy);
            task.setSourceLocationCode(candidate.getLocationCode());
            task.setSourceLpn(candidate.getLpn());
            task.setLotNumber(candidate.getLotNumber());
            task.setExpiryDate(candidate.getExpiryDate());
            task.setDestinationPickLocationCode(req.getDestinationPickLocationCode());
            task.setTargetLpn(req.getTargetLpn());
            task.setRequestedQty(takeQty);
            task.setPickFaceMinThreshold(minThreshold);
            task.setPickFaceMaxThreshold(maxThreshold);
            task.setPickFaceQtyAtTrigger(currentPickQty);
            task.setPriority(currentPickQty <= 0.0 ? "URGENT" : "HIGH");
            task.setStatus("PENDING");

            ReplenishmentTask saved = replenishmentRepository.save(task);
            createdTasks.add(saved);

            emitCreatedEvent(tenantId, warehouseId, saved);
            remainingToSource -= takeQty;
        }

        return createdTasks;
    }

    /**
     * Creates a Wave-Demand, Emergency Short-Pick, or Manual replenishment task.
     * Auto-sources reserve bin & LPN via FEFO/FIFO if sourceLocationCode / sourceLpn are omitted.
     */
    @Transactional
    public ReplenishmentTask createReplenishmentTask(CreateReplenishmentRequest req) {
        String tenantId = TenantContext.getTenantId();
        String warehouseId = requireWarehouseId();

        String taskNumber = (req.getTaskNumber() != null && !req.getTaskNumber().isBlank())
                ? req.getTaskNumber()
                : "REP-" + UUID.randomUUID().toString().substring(0, 8).toUpperCase();

        replenishmentRepository.findByTenantIdAndWarehouseIdAndTaskNumber(tenantId, warehouseId, taskNumber)
                .ifPresent(existing -> {
                    throw new IllegalArgumentException("Replenishment task already exists: " + taskNumber);
                });

        String sourceLoc = req.getSourceLocationCode();
        String sourceLpn = req.getSourceLpn();
        String lotNumber = req.getLotNumber();

        if (sourceLoc == null || sourceLoc.isBlank() || sourceLpn == null || sourceLpn.isBlank()) {
            List<ReserveStockCandidate> candidates = integrationClient.findReserveCandidates(
                    tenantId, warehouseId, req.getSkuCode(), req.getAllocationStrategy(), req.getDestinationPickLocationCode());
            ReserveStockCandidate best = candidates.stream()
                    .filter(c -> c.getAvailableQty() + 0.001 >= req.getRequestedQty())
                    .findFirst()
                    .orElseThrow(() -> new IllegalStateException(
                            "No single reserve LPN has sufficient availableQty (" + req.getRequestedQty() + ") for SKU " + req.getSkuCode()));
            sourceLoc = best.getLocationCode();
            sourceLpn = best.getLpn();
            if (lotNumber == null || lotNumber.isBlank()) {
                lotNumber = best.getLotNumber();
            }
        }

        ReplenishmentTask task = new ReplenishmentTask();
        task.setTenantId(tenantId);
        task.setWarehouseId(warehouseId);
        task.setTaskNumber(taskNumber);
        task.setReplenishmentType(req.getReplenishmentType() != null ? req.getReplenishmentType().toUpperCase() : "MANUAL");
        task.setTriggerReferenceNumber(req.getTriggerReferenceNumber());
        task.setOwnerCustomerCode(req.getOwnerCustomerCode());
        task.setSkuCode(req.getSkuCode());
        task.setSkuDescription(req.getSkuDescription());
        task.setUom(req.getUom());
        task.setAllocationStrategy(req.getAllocationStrategy());
        task.setSourceLocationCode(sourceLoc);
        task.setSourceLpn(sourceLpn);
        task.setLotNumber(lotNumber != null ? lotNumber : "NONE");
        task.setExpiryDate(req.getExpiryDate());
        task.setDestinationPickLocationCode(req.getDestinationPickLocationCode());
        task.setTargetLpn(req.getTargetLpn());
        task.setRequestedQty(req.getRequestedQty());
        task.setPriority(req.getPriority() != null ? req.getPriority().toUpperCase() : "HIGH");
        task.setCustomAttributes(req.getCustomAttributes());

        if (req.getAssignedOperatorId() != null && !req.getAssignedOperatorId().isBlank()) {
            task.setAssignedOperatorId(req.getAssignedOperatorId());
            task.setAssignedAt(Instant.now());
            task.setStatus("ASSIGNED");
        } else {
            task.setStatus("PENDING");
        }

        ReplenishmentTask saved = replenishmentRepository.save(task);
        emitCreatedEvent(tenantId, warehouseId, saved);
        return saved;
    }

    @Transactional
    public ReplenishmentTask assignTask(String taskNumber, String operatorId) {
        ReplenishmentTask task = getByTaskNumber(taskNumber);
        if (!"PENDING".equals(task.getStatus()) && !"ASSIGNED".equals(task.getStatus())) {
            throw new IllegalStateException("Cannot assign replenishment task in status: " + task.getStatus());
        }
        task.setAssignedOperatorId(operatorId);
        task.setAssignedAt(Instant.now());
        task.setStatus("ASSIGNED");
        return replenishmentRepository.save(task);
    }

    @Transactional
    public ReplenishmentTask startTask(String taskNumber, String operatorId) {
        ReplenishmentTask task = getByTaskNumber(taskNumber);
        if (!"PENDING".equals(task.getStatus()) && !"ASSIGNED".equals(task.getStatus())) {
            throw new IllegalStateException("Cannot start replenishment task in status: " + task.getStatus());
        }
        task.setAssignedOperatorId(operatorId);
        if (task.getAssignedAt() == null) {
            task.setAssignedAt(Instant.now());
        }
        task.setStartedAt(Instant.now());
        task.setStatus("IN_PROGRESS");
        return replenishmentRepository.save(task);
    }

    /**
     * RF Handheld scan confirmation for Reserve -> Forward Pick-Face stock replenishment.
     * Emits REPLENISHMENT_COMPLETED so wms-inventory-service executes the bin-to-bin transfer.
     */
    @Transactional
    public ReplenishmentTask completeReplenishment(String taskNumber, CompleteReplenishmentRequest req) {
        String tenantId = TenantContext.getTenantId();
        String warehouseId = requireWarehouseId();

        ReplenishmentTask task = getByTaskNumber(taskNumber);
        if ("COMPLETED".equals(task.getStatus()) || "CANCELLED".equals(task.getStatus())) {
            throw new IllegalStateException("Replenishment task is already closed: " + task.getStatus());
        }

        if (!task.getSourceLocationCode().equalsIgnoreCase(req.getScannedSourceLocationCode().trim())) {
            throw new IllegalArgumentException(String.format(
                    "Source bin mismatch: expected %s but scanned %s",
                    task.getSourceLocationCode(), req.getScannedSourceLocationCode()
            ));
        }
        if (!task.getSourceLpn().equalsIgnoreCase(req.getScannedSourceLpn().trim())) {
            throw new IllegalArgumentException(String.format(
                    "Source LPN mismatch: expected %s but scanned %s",
                    task.getSourceLpn(), req.getScannedSourceLpn()
            ));
        }
        if (!task.getDestinationPickLocationCode().equalsIgnoreCase(req.getScannedDestinationLocationCode().trim())) {
            throw new IllegalArgumentException(String.format(
                    "Destination pick bin mismatch: expected %s but scanned %s",
                    task.getDestinationPickLocationCode(), req.getScannedDestinationLocationCode()
            ));
        }

        double movedQty = req.getConfirmedQty() != null ? req.getConfirmedQty() : task.getRequestedQty();
        String effectiveTargetLpn = (req.getTargetLpn() != null && !req.getTargetLpn().isBlank())
                ? req.getTargetLpn()
                : (task.getTargetLpn() != null && !task.getTargetLpn().isBlank() ? task.getTargetLpn() : task.getSourceLpn());

        task.setAssignedOperatorId(req.getOperatorId());
        if (task.getStartedAt() == null) {
            task.setStartedAt(Instant.now());
        }
        task.setReplenishedQty(movedQty);
        task.setTargetLpn(effectiveTargetLpn);
        task.setCompletedAt(Instant.now());
        task.setStatus("COMPLETED");

        ReplenishmentTask saved = replenishmentRepository.save(task);

        outboxPublisher.recordEvent(
                tenantId,
                "ReplenishmentTask",
                saved.getId(),
                "REPLENISHMENT_COMPLETED",
                INVENTORY_MOVEMENTS_TOPIC,
                Map.ofEntries(
                        Map.entry("tenantId", tenantId),
                        Map.entry("warehouseId", warehouseId),
                        Map.entry("taskNumber", saved.getTaskNumber()),
                        Map.entry("replenishmentType", saved.getReplenishmentType()),
                        Map.entry("lpn", saved.getSourceLpn()),
                        Map.entry("targetLpn", effectiveTargetLpn),
                        Map.entry("skuCode", saved.getSkuCode()),
                        Map.entry("uom", saved.getUom()),
                        Map.entry("quantity", movedQty),
                        Map.entry("lotNumber", String.valueOf(saved.getLotNumber())),
                        Map.entry("fromLocationCode", saved.getSourceLocationCode()),
                        Map.entry("toLocationCode", saved.getDestinationPickLocationCode()),
                        Map.entry("completedBy", req.getOperatorId())
                )
        );
        return saved;
    }

    @Transactional
    public ReplenishmentTask cancelTask(String taskNumber, String reason) {
        ReplenishmentTask task = getByTaskNumber(taskNumber);
        if ("COMPLETED".equals(task.getStatus())) {
            throw new IllegalStateException("Cannot cancel an already COMPLETED replenishment task");
        }
        task.setStatus("CANCELLED");
        task.setCancelReason(reason != null ? reason : "Cancelled by supervisor");
        return replenishmentRepository.save(task);
    }

    public ReplenishmentTask getByTaskNumber(String taskNumber) {
        String tenantId = TenantContext.getTenantId();
        String warehouseId = requireWarehouseId();
        return replenishmentRepository.findByTenantIdAndWarehouseIdAndTaskNumber(tenantId, warehouseId, taskNumber)
                .orElseThrow(() -> new IllegalArgumentException("Replenishment task not found: " + taskNumber));
    }

    public List<ReplenishmentTask> listTasks(String status) {
        String tenantId = TenantContext.getTenantId();
        String warehouseId = requireWarehouseId();
        if (status != null && !status.isBlank()) {
            return replenishmentRepository.findByTenantIdAndWarehouseIdAndStatus(tenantId, warehouseId, status.toUpperCase());
        }
        return replenishmentRepository.findByTenantIdAndWarehouseId(tenantId, warehouseId);
    }

    public List<ReplenishmentTask> listOperatorQueue(String operatorId) {
        String tenantId = TenantContext.getTenantId();
        String warehouseId = requireWarehouseId();
        return replenishmentRepository.findByTenantIdAndWarehouseIdAndAssignedOperatorIdAndStatusIn(
                tenantId, warehouseId, operatorId, List.of("ASSIGNED", "IN_PROGRESS"));
    }

    private void emitCreatedEvent(String tenantId, String warehouseId, ReplenishmentTask task) {
        outboxPublisher.recordEvent(
                tenantId,
                "ReplenishmentTask",
                task.getId(),
                "REPLENISHMENT_TASK_CREATED",
                INVENTORY_MOVEMENTS_TOPIC,
                Map.ofEntries(
                        Map.entry("tenantId", tenantId),
                        Map.entry("warehouseId", warehouseId),
                        Map.entry("taskNumber", task.getTaskNumber()),
                        Map.entry("replenishmentType", task.getReplenishmentType()),
                        Map.entry("skuCode", task.getSkuCode()),
                        Map.entry("sourceLocationCode", task.getSourceLocationCode()),
                        Map.entry("sourceLpn", task.getSourceLpn()),
                        Map.entry("destinationPickLocationCode", task.getDestinationPickLocationCode()),
                        Map.entry("requestedQty", task.getRequestedQty()),
                        Map.entry("priority", task.getPriority())
                )
        );
    }

    private String requireWarehouseId() {
        String wh = TenantContext.getWarehouseId();
        if (wh == null || wh.isBlank()) {
            throw new IllegalArgumentException("X-Warehouse-Id header is required");
        }
        return wh;
    }
}