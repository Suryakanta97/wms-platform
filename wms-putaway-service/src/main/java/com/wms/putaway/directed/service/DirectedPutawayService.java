package com.wms.putaway.directed.service;

import com.wms.common.outbox.OutboxPublisher;
import com.wms.common.tenant.TenantContext;
import com.wms.putaway.directed.client.RulesEngineClient;
import com.wms.putaway.directed.client.RulesEngineClient.PutawayRecommendation;
import com.wms.putaway.directed.dto.AssignPutawayRequest;
import com.wms.putaway.directed.dto.CompletePutawayRequest;
import com.wms.putaway.directed.dto.CreatePutawayTaskRequest;
import com.wms.putaway.directed.model.PutawayTask;
import com.wms.putaway.directed.repository.PutawayTaskRepository;
import com.wms.putaway.suggestedloc.service.SuggestedLocationEngineService;
import com.wms.putaway.suggestedloc.service.SuggestedLocationEngineService.ResolvedPutawayTarget;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

@Service
@RequiredArgsConstructor
public class DirectedPutawayService {

    private static final String INVENTORY_MOVEMENTS_TOPIC = "wms.inventory.movements";
    private static final List<String> ACTIVE_TASK_STATUSES = List.of("PENDING", "ASSIGNED", "IN_PROGRESS");

    private final PutawayTaskRepository putawayRepository;
    private final RulesEngineClient rulesEngineClient;
    private final OutboxPublisher outboxPublisher;
    private final SuggestedLocationEngineService suggestedLocationEngineService;

    @Transactional
    public PutawayTask createDirectedTask(CreatePutawayTaskRequest req) {
        String tenantId = TenantContext.getTenantId();
        String warehouseId = requireWarehouseId();

        // Prevent duplicate active putaway tasks for the same LPN
        putawayRepository.findFirstByTenantIdAndWarehouseIdAndLpnAndStatusIn(
                        tenantId, warehouseId, req.getLpn(), ACTIVE_TASK_STATUSES)
                .ifPresent(existing -> {
                    throw new IllegalStateException(
                            "LPN " + req.getLpn() + " already has an active putaway task: " + existing.getTaskNumber());
                });

        String taskNumber = (req.getTaskNumber() != null && !req.getTaskNumber().isBlank())
                ? req.getTaskNumber()
                : "PUT-" + UUID.randomUUID().toString().substring(0, 8).toUpperCase();

        putawayRepository.findByTenantIdAndWarehouseIdAndTaskNumber(tenantId, warehouseId, taskNumber)
                .ifPresent(existing -> {
                    throw new IllegalArgumentException("Putaway task already exists: " + taskNumber);
                });

        PutawayTask task = new PutawayTask();
        task.setTenantId(tenantId);
        task.setWarehouseId(warehouseId);
        task.setTaskNumber(taskNumber);
        task.setPutawayType(req.getPutawayType() != null ? req.getPutawayType().toUpperCase() : "INBOUND_RECEIPT");
        task.setSourceDocumentType(req.getSourceDocumentType());
        task.setSourceDocumentNumber(req.getSourceDocumentNumber());
        task.setOwnerCustomerCode(req.getOwnerCustomerCode());
        task.setLpn(req.getLpn());
        task.setSkuCode(req.getSkuCode());
        task.setSkuDescription(req.getSkuDescription());
        task.setUom(req.getUom());
        task.setQuantity(req.getQuantity());
        task.setLotNumber(req.getLotNumber());
        task.setExpiryDate(req.getExpiryDate());
        task.setStorageClass(req.getStorageClass());
        task.setVelocityClass(req.getVelocityClass());
        task.setSourceLocationCode(req.getSourceLocationCode());
        task.setPriority(req.getPriority() != null ? req.getPriority().toUpperCase() : "NORMAL");

        Map<String, Object> attrs = req.getCustomAttributes() != null
                ? new LinkedHashMap<>(req.getCustomAttributes())
                : new LinkedHashMap<>();

        if (req.getPreferredBinCode() != null && !req.getPreferredBinCode().isBlank()) {
            task.setRecommendedBinCode(req.getPreferredBinCode());
            task.setRecommendedZoneCode("MANUAL_OVERRIDE");
            task.setPutawayStrategy("MANUAL_BIN");
            task.setAppliedRuleName("MANUAL_OVERRIDE");
        } else {
            // 1. Evaluate dynamic putaway rule for preferred zone & fallback bin
            PutawayRecommendation rec = rulesEngineClient.evaluatePutaway(
                    tenantId, warehouseId, req.getSkuCode(),
                    req.getStorageClass(), req.getVelocityClass(), req.getUom());

            // 2. Extract optional itemType / physical dimensions from customAttributes or storageClass
            String explicitItemType = extractStringAttr(attrs, "itemType", req.getStorageClass());
            Double explicitWeightKg = extractDoubleAttr(attrs, "unitWeightKg");
            Double explicitVolumeCbm = extractDoubleAttr(attrs, "unitVolumeCbm");

            // 3. Run SuggestedLocationEngine to select optimal bin by item type, size/capacity & ABC velocity
            ResolvedPutawayTarget suggested = suggestedLocationEngineService.resolveForPutawayEvent(
                    req.getSkuCode(),
                    req.getQuantity() != null ? req.getQuantity() : 1.0,
                    req.getUom(),
                    req.getLotNumber(),
                    explicitItemType,
                    explicitWeightKg,
                    explicitVolumeCbm,
                    rec.getTargetZone(),
                    rec.getTargetBin()
            );

            if (!suggested.usedFallback()) {
                task.setRecommendedBinCode(suggested.targetLocationCode());
                task.setRecommendedZoneCode(suggested.ergonomicTier());
                task.setPutawayStrategy("SUGGESTED_LOC_ENGINE");
                task.setAppliedRuleName(String.format("%s (Score=%.1f)", suggested.suggestionId(), suggested.matchScore()));
            } else {
                task.setRecommendedZoneCode(rec.getTargetZone());
                task.setRecommendedBinCode(rec.getTargetBin());
                task.setPutawayStrategy(rec.getStrategy());
                task.setAppliedRuleName(rec.getMatchedRuleName());
            }

            attrs.put("suggestedLocationId", suggested.suggestionId());
            attrs.put("suggestedErgonomicTier", suggested.ergonomicTier());
            attrs.put("suggestedMatchScore", suggested.matchScore());
            attrs.put("suggestedSelectionReason", suggested.selectionReason());
        }

        task.setCustomAttributes(attrs);

        if (req.getAssignedOperatorId() != null && !req.getAssignedOperatorId().isBlank()) {
            task.setAssignedOperatorId(req.getAssignedOperatorId());
            task.setAssignedAt(Instant.now());
            task.setStatus("ASSIGNED");
        } else {
            task.setStatus("PENDING");
        }

        PutawayTask saved = putawayRepository.save(task);

        outboxPublisher.recordEvent(
                tenantId,
                "PutawayTask",
                saved.getId(),
                "PUTAWAY_TASK_CREATED",
                INVENTORY_MOVEMENTS_TOPIC,
                Map.ofEntries(
                        Map.entry("tenantId", tenantId),
                        Map.entry("warehouseId", warehouseId),
                        Map.entry("taskNumber", saved.getTaskNumber()),
                        Map.entry("lpn", saved.getLpn()),
                        Map.entry("skuCode", saved.getSkuCode()),
                        Map.entry("quantity", saved.getQuantity()),
                        Map.entry("sourceLocationCode", saved.getSourceLocationCode()),
                        Map.entry("recommendedBinCode", saved.getRecommendedBinCode()),
                        Map.entry("putawayStrategy", saved.getPutawayStrategy()),
                        Map.entry("status", saved.getStatus())
                )
        );
        return saved;
    }

    @Transactional
    public PutawayTask assignTask(String taskNumber, AssignPutawayRequest req) {
        PutawayTask task = getByTaskNumber(taskNumber);
        if (!"PENDING".equals(task.getStatus()) && !"ASSIGNED".equals(task.getStatus())) {
            throw new IllegalStateException("Cannot assign putaway task in status: " + task.getStatus());
        }

        task.setAssignedOperatorId(req.getOperatorId());
        task.setAssignedAt(Instant.now());
        task.setStatus("ASSIGNED");
        return putawayRepository.save(task);
    }

    @Transactional
    public PutawayTask startTask(String taskNumber, String operatorId) {
        PutawayTask task = getByTaskNumber(taskNumber);
        if (!"PENDING".equals(task.getStatus()) && !"ASSIGNED".equals(task.getStatus())) {
            throw new IllegalStateException("Cannot start putaway task in status: " + task.getStatus());
        }

        task.setAssignedOperatorId(operatorId);
        if (task.getAssignedAt() == null) {
            task.setAssignedAt(Instant.now());
        }
        task.setStartedAt(Instant.now());
        task.setStatus("IN_PROGRESS");
        return putawayRepository.save(task);
    }

    /**
     * RF Handheld confirmation when operator scans the LPN and places it into the destination storage bin.
     * Emits PUTAWAY_COMPLETED so wms-inventory-service moves stock from staging to actualBinCode as AVAILABLE.
     */
    @Transactional
    public PutawayTask completePutaway(String taskNumber, CompletePutawayRequest req) {
        String tenantId = TenantContext.getTenantId();
        String warehouseId = requireWarehouseId();

        PutawayTask task = getByTaskNumber(taskNumber);
        if ("COMPLETED".equals(task.getStatus()) || "CANCELLED".equals(task.getStatus())) {
            throw new IllegalStateException("Putaway task is already closed with status: " + task.getStatus());
        }

        if (!task.getLpn().equalsIgnoreCase(req.getScannedLpn().trim())) {
            throw new IllegalArgumentException(String.format(
                    "LPN scan mismatch: task expects %s but operator scanned %s",
                    task.getLpn(), req.getScannedLpn()
            ));
        }

        String targetBin = req.getScannedBinCode().trim();
        if (!targetBin.equalsIgnoreCase(task.getRecommendedBinCode())
                && (req.getOverrideReason() == null || req.getOverrideReason().isBlank())) {
            throw new IllegalArgumentException(String.format(
                    "Scanned bin %s differs from directed bin %s; overrideReason is required",
                    targetBin, task.getRecommendedBinCode()
            ));
        }

        task.setAssignedOperatorId(req.getOperatorId());
        if (task.getStartedAt() == null) {
            task.setStartedAt(Instant.now());
        }
        task.setActualBinCode(targetBin);
        task.setBinOverrideReason(req.getOverrideReason());
        task.setCompletedAt(Instant.now());
        task.setStatus("COMPLETED");

        PutawayTask saved = putawayRepository.save(task);

        outboxPublisher.recordEvent(
                tenantId,
                "PutawayTask",
                saved.getId(),
                "PUTAWAY_COMPLETED",
                INVENTORY_MOVEMENTS_TOPIC,
                Map.ofEntries(
                        Map.entry("tenantId", tenantId),
                        Map.entry("warehouseId", warehouseId),
                        Map.entry("taskNumber", saved.getTaskNumber()),
                        Map.entry("putawayType", saved.getPutawayType()),
                        Map.entry("lpn", saved.getLpn()),
                        Map.entry("skuCode", saved.getSkuCode()),
                        Map.entry("uom", saved.getUom()),
                        Map.entry("quantity", saved.getQuantity()),
                        Map.entry("lotNumber", String.valueOf(saved.getLotNumber())),
                        Map.entry("fromLocationCode", saved.getSourceLocationCode()),
                        Map.entry("toLocationCode", saved.getActualBinCode()),
                        Map.entry("completedBy", req.getOperatorId())
                )
        );
        return saved;
    }

    @Transactional
    public PutawayTask cancelTask(String taskNumber, String reason) {
        PutawayTask task = getByTaskNumber(taskNumber);
        if ("COMPLETED".equals(task.getStatus())) {
            throw new IllegalStateException("Cannot cancel an already COMPLETED putaway task");
        }
        task.setStatus("CANCELLED");
        task.setCancelReason(reason != null ? reason : "Cancelled by supervisor");
        return putawayRepository.save(task);
    }

    public PutawayTask getByTaskNumber(String taskNumber) {
        String tenantId = TenantContext.getTenantId();
        String warehouseId = requireWarehouseId();
        return putawayRepository.findByTenantIdAndWarehouseIdAndTaskNumber(tenantId, warehouseId, taskNumber)
                .orElseThrow(() -> new IllegalArgumentException("Putaway task not found: " + taskNumber));
    }

    public List<PutawayTask> listTasks(String status) {
        String tenantId = TenantContext.getTenantId();
        String warehouseId = requireWarehouseId();
        if (status != null && !status.isBlank()) {
            return putawayRepository.findByTenantIdAndWarehouseIdAndStatus(tenantId, warehouseId, status.toUpperCase());
        }
        return putawayRepository.findByTenantIdAndWarehouseId(tenantId, warehouseId);
    }

    public List<PutawayTask> listOperatorQueue(String operatorId) {
        String tenantId = TenantContext.getTenantId();
        String warehouseId = requireWarehouseId();
        return putawayRepository.findByTenantIdAndWarehouseIdAndAssignedOperatorIdAndStatusIn(
                tenantId, warehouseId, operatorId, List.of("ASSIGNED", "IN_PROGRESS"));
    }

    private String extractStringAttr(Map<String, Object> attrs, String key, String fallback) {
        Object val = attrs.get(key);
        if (val != null && !String.valueOf(val).isBlank() && !"null".equalsIgnoreCase(String.valueOf(val))) {
            return String.valueOf(val).trim();
        }
        return fallback;
    }

    private Double extractDoubleAttr(Map<String, Object> attrs, String key) {
        Object val = attrs.get(key);
        if (val == null || "null".equalsIgnoreCase(String.valueOf(val))) {
            return null;
        }
        try {
            return Double.parseDouble(String.valueOf(val));
        } catch (NumberFormatException ex) {
            return null;
        }
    }

    private String requireWarehouseId() {
        String wh = TenantContext.getWarehouseId();
        if (wh == null || wh.isBlank()) {
            throw new IllegalArgumentException("X-Warehouse-Id header is required");
        }
        return wh;
    }
}