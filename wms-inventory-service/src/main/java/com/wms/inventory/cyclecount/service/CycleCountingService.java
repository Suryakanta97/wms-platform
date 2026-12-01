package com.wms.inventory.cyclecount.service;

import com.wms.common.outbox.OutboxPublisher;
import com.wms.common.tenant.TenantContext;
import com.wms.inventory.cyclecount.dto.ApproveOrRecountRequest;
import com.wms.inventory.cyclecount.dto.CounterWorksheetView;
import com.wms.inventory.cyclecount.dto.CounterWorksheetView.WorksheetLine;
import com.wms.inventory.cyclecount.dto.CreateCycleCountRequest;
import com.wms.inventory.cyclecount.dto.SubmitCycleCountRequest;
import com.wms.inventory.cyclecount.dto.SubmitCycleCountRequest.LineCountSubmission;
import com.wms.inventory.cyclecount.model.CycleCountLine;
import com.wms.inventory.cyclecount.model.CycleCountOrder;
import com.wms.inventory.cyclecount.repository.CycleCountOrderRepository;
import com.wms.inventory.stock.dto.StockBlockRequest;
import com.wms.inventory.stock.model.InventoryBalance;
import com.wms.inventory.stock.repository.InventoryBalanceRepository;
import com.wms.inventory.stock.service.InventoryManagementService;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.UUID;

@Service
@RequiredArgsConstructor
public class CycleCountingService {

    private static final String INVENTORY_MOVEMENTS_TOPIC = "wms.inventory.movements";

    private final CycleCountOrderRepository countRepository;
    private final InventoryBalanceRepository balanceRepository;
    private final InventoryManagementService inventoryService;
    private final OutboxPublisher outboxPublisher;

    /**
     * Generates a Cycle Count Order by snapshotting matching InventoryBalance records
     * (filtered by locationCodes, locationPrefix, skuCodes, and/or ownerCustomerCode).
     */
    @Transactional
    public CycleCountOrder createCycleCount(CreateCycleCountRequest req) {
        String tenantId = TenantContext.getTenantId();
        String warehouseId = requireWarehouseId();

        String countNumber = (req.getCountNumber() != null && !req.getCountNumber().isBlank())
                ? req.getCountNumber().trim()
                : "CC-" + UUID.randomUUID().toString().substring(0, 8).toUpperCase();

        countRepository.findByTenantIdAndWarehouseIdAndCountNumber(tenantId, warehouseId, countNumber)
                .ifPresent(existing -> {
                    throw new IllegalArgumentException("Cycle count already exists: " + countNumber);
                });

        List<InventoryBalance> allBalances = balanceRepository.findByTenantIdAndWarehouseId(tenantId, warehouseId);
        List<InventoryBalance> matchedBalances = allBalances.stream()
                .filter(b -> req.isIncludeZeroBalanceLocations() || (b.getOnHandQty() != null && b.getOnHandQty() > 0.0))
                .filter(b -> req.getOwnerCustomerCode() == null || req.getOwnerCustomerCode().isBlank()
                        || req.getOwnerCustomerCode().equalsIgnoreCase(b.getOwnerCustomerCode()))
                .filter(b -> req.getLocationCodes() == null || req.getLocationCodes().isEmpty()
                        || req.getLocationCodes().stream().anyMatch(loc -> loc.equalsIgnoreCase(b.getLocationCode())))
                .filter(b -> req.getLocationPrefix() == null || req.getLocationPrefix().isBlank()
                        || b.getLocationCode().toUpperCase().startsWith(req.getLocationPrefix().trim().toUpperCase()))
                .filter(b -> req.getSkuCodes() == null || req.getSkuCodes().isEmpty()
                        || req.getSkuCodes().stream().anyMatch(sku -> sku.equalsIgnoreCase(b.getSkuCode())))
                .sorted(Comparator
                        .comparing(InventoryBalance::getLocationCode)
                        .thenComparing(InventoryBalance::getLpn)
                        .thenComparing(InventoryBalance::getSkuCode))
                .toList();

        // Support explicit zero-stock verification when a bin currently has no InventoryBalance document
        List<CycleCountLine> countLines = new ArrayList<>();
        Map<String, Double> unitCosts = req.getUnitCostBySku() != null ? req.getUnitCostBySku() : Map.of();

        if (matchedBalances.isEmpty()
                && "ZERO_STOCK_VERIFICATION".equalsIgnoreCase(req.getCountType())
                && req.getLocationCodes() != null && !req.getLocationCodes().isEmpty()
                && req.getSkuCodes() != null && !req.getSkuCodes().isEmpty()) {

            int lineSeq = 1;
            for (String loc : req.getLocationCodes()) {
                for (String sku : req.getSkuCodes()) {
                    countLines.add(CycleCountLine.builder()
                            .lineNumber(lineSeq++)
                            .locationCode(loc.trim())
                            .lpn("LOOSE")
                            .skuCode(sku.trim())
                            .uom("EACH")
                            .lotNumber("NONE")
                            .abcVelocityClass(req.getAbcVelocityClass())
                            .systemBookOnHandQty(0.0)
                            .systemBookAvailableQty(0.0)
                            .systemBookReservedQty(0.0)
                            .systemBookBlockedQty(0.0)
                            .frozenQty(0.0)
                            .unitCost(unitCosts.getOrDefault(sku.trim(), 0.0))
                            .lineStatus("PENDING")
                            .build());
                }
            }
        } else {
            if (matchedBalances.isEmpty()) {
                throw new IllegalStateException(
                        "No matching inventory balances found for cycle count criteria in warehouse " + warehouseId);
            }

            int lineSeq = 1;
            for (InventoryBalance bal : matchedBalances) {
                double onHand = bal.getOnHandQty() != null ? bal.getOnHandQty() : 0.0;
                double avail = bal.getAvailableQty() != null ? bal.getAvailableQty() : 0.0;
                double res = bal.getReservedQty() != null ? bal.getReservedQty() : 0.0;
                double blk = bal.getBlockedQty() != null ? bal.getBlockedQty() : 0.0;
                double frozen = 0.0;

                // Optionally freeze available stock during active counting so outbound allocation skips the bin
                if (req.isFreezeBinsDuringCount() && avail > 0.0) {
                    StockBlockRequest blockReq = new StockBlockRequest();
                    blockReq.setLocationCode(bal.getLocationCode());
                    blockReq.setLpn(bal.getLpn());
                    blockReq.setSkuCode(bal.getSkuCode());
                    blockReq.setLotNumber(bal.getLotNumber());
                    blockReq.setQuantity(avail);
                    blockReq.setHoldStatus("CYCLE_COUNT_FREEZE");
                    blockReq.setReasonCode("FROZEN_FOR_" + countNumber);
                    blockReq.setOperatorId("CYCLE_COUNT_ENGINE");
                    inventoryService.blockStock(blockReq);
                    frozen = avail;
                }

                countLines.add(CycleCountLine.builder()
                        .lineNumber(lineSeq++)
                        .locationCode(bal.getLocationCode())
                        .lpn(bal.getLpn())
                        .skuCode(bal.getSkuCode())
                        .uom(bal.getUom())
                        .lotNumber(bal.getLotNumber())
                        .abcVelocityClass(req.getAbcVelocityClass())
                        .systemBookOnHandQty(onHand)
                        .systemBookAvailableQty(avail)
                        .systemBookReservedQty(res)
                        .systemBookBlockedQty(blk)
                        .frozenQty(frozen)
                        .unitCost(unitCosts.getOrDefault(bal.getSkuCode(), 0.0))
                        .lineStatus("PENDING")
                        .build());
            }
        }

        double totalSysQty = countLines.stream().mapToDouble(CycleCountLine::getSystemBookOnHandQty).sum();

        CycleCountOrder order = new CycleCountOrder();
        order.setTenantId(tenantId);
        order.setWarehouseId(warehouseId);
        order.setCountNumber(countNumber);
        order.setCountType(req.getCountType() != null ? req.getCountType().trim().toUpperCase() : "BIN_AUDIT");
        order.setAbcVelocityClass(req.getAbcVelocityClass());
        order.setOwnerCustomerCode(req.getOwnerCustomerCode());
        order.setBlindCount(req.isBlindCount());
        order.setFreezeBinsDuringCount(req.isFreezeBinsDuringCount());
        order.setAutoApproveTolerancePct(req.getAutoApproveTolerancePct() != null ? req.getAutoApproveTolerancePct() : 0.0);
        order.setAutoApproveMaxUnits(req.getAutoApproveMaxUnits() != null ? req.getAutoApproveMaxUnits() : 0.0);
        order.setScheduledDate(req.getScheduledDate() != null ? req.getScheduledDate() : LocalDate.now());
        order.setPriority(req.getPriority() != null ? req.getPriority().trim().toUpperCase() : "NORMAL");
        order.setTotalLines(countLines.size());
        order.setCountedLines(0);
        order.setDiscrepancyLineCount(0);
        order.setTotalSystemQty(Math.round(totalSysQty * 1000.0) / 1000.0);
        order.setTotalFinalCountedQty(0.0);
        order.setNetVarianceQty(0.0);
        order.setInventoryAccuracyPct(100.0);
        order.setLines(countLines);
        order.setAssignedOperatorId(req.getAssignedOperatorId());
        order.setStatus("OPEN");
        order.setCustomAttributes(req.getCustomAttributes());

        CycleCountOrder saved = countRepository.save(order);

        outboxPublisher.recordEvent(
                tenantId,
                "CycleCountOrder",
                saved.getId(),
                "CYCLE_COUNT_CREATED",
                INVENTORY_MOVEMENTS_TOPIC,
                Map.ofEntries(
                        Map.entry("tenantId", tenantId),
                        Map.entry("warehouseId", warehouseId),
                        Map.entry("countNumber", saved.getCountNumber()),
                        Map.entry("countType", saved.getCountType()),
                        Map.entry("blindCount", saved.isBlindCount()),
                        Map.entry("freezeBinsDuringCount", saved.isFreezeBinsDuringCount()),
                        Map.entry("totalLines", saved.getTotalLines()),
                        Map.entry("totalSystemQty", saved.getTotalSystemQty())
                )
        );
        return saved;
    }

    /**
     * Returns an RF handheld worksheet that hides book quantities when blindCount is enabled.
     */
    public CounterWorksheetView getCounterWorksheet(String countNumber) {
        CycleCountOrder order = getByCountNumber(countNumber);
        List<WorksheetLine> lines = order.getLines().stream()
                .map(l -> WorksheetLine.builder()
                        .lineNumber(l.getLineNumber())
                        .locationCode(l.getLocationCode())
                        .lpn(l.getLpn())
                        .skuCode(l.getSkuCode())
                        .uom(l.getUom())
                        .lotNumber(l.getLotNumber())
                        .lineStatus(l.getLineStatus())
                        .expectedBookQty(order.isBlindCount() ? null : l.getSystemBookOnHandQty())
                        .recordedCountQty(l.getFinalCountedQty())
                        .build())
                .toList();

        return CounterWorksheetView.builder()
                .countNumber(order.getCountNumber())
                .countType(order.getCountType())
                .blindCount(order.isBlindCount())
                .status(order.getStatus())
                .lines(lines)
                .build();
    }

    /**
     * Records Pass-1 physical count or Pass-2 supervisor recount quantities from an RF terminal.
     * Auto-posts adjustments if all variances fall within tolerance; otherwise moves to PENDING_APPROVAL.
     */
    @Transactional
    public CycleCountOrder submitCounts(String countNumber, SubmitCycleCountRequest req) {
        String tenantId = TenantContext.getTenantId();
        String warehouseId = requireWarehouseId();

        CycleCountOrder order = getByCountNumber(countNumber);
        if ("APPROVED_AND_POSTED".equals(order.getStatus()) || "CANCELLED".equals(order.getStatus())) {
            throw new IllegalStateException("Cycle count is already closed with status: " + order.getStatus());
        }

        Instant now = Instant.now();
        if (order.getStartedAt() == null) {
            order.setStartedAt(now);
        }

        for (LineCountSubmission sub : req.getCounts()) {
            CycleCountLine line = order.getLines().stream()
                    .filter(l -> l.getLineNumber().equals(sub.getLineNumber()))
                    .findFirst()
                    .orElseThrow(() -> new IllegalArgumentException(
                            "Line " + sub.getLineNumber() + " not found on cycle count " + countNumber));

            if (!line.getLocationCode().equalsIgnoreCase(sub.getScannedLocationCode().trim())) {
                throw new IllegalArgumentException(String.format(
                        "Bin scan mismatch on line %d: expected %s but scanned %s",
                        line.getLineNumber(), line.getLocationCode(), sub.getScannedLocationCode()
                ));
            }
            if (!line.getLpn().equalsIgnoreCase(sub.getScannedLpn().trim())) {
                throw new IllegalArgumentException(String.format(
                        "LPN scan mismatch on line %d: expected %s but scanned %s",
                        line.getLineNumber(), line.getLpn(), sub.getScannedLpn()
                ));
            }

            if (req.isRecountPass()) {
                line.setRecountQty(sub.getCountedQty());
                line.setRecountedByOperatorId(req.getOperatorId());
                line.setRecountedAt(now);
                line.setLineStatus("RECOUNTED");
            } else {
                line.setFirstCountedQty(sub.getCountedQty());
                line.setFirstCountedByOperatorId(req.getOperatorId());
                line.setFirstCountedAt(now);
                line.setLineStatus("COUNTED");
            }

            line.setFinalCountedQty(sub.getCountedQty());
            double variance = Math.round((sub.getCountedQty() - line.getSystemBookOnHandQty()) * 1000.0) / 1000.0;
            line.setVarianceQty(variance);

            double varPct = 0.0;
            if (line.getSystemBookOnHandQty() > 0.0) {
                varPct = Math.abs(variance) / line.getSystemBookOnHandQty() * 100.0;
            } else if (Math.abs(variance) > 0.0) {
                varPct = 100.0;
            }
            line.setVariancePct(Math.round(varPct * 100.0) / 100.0);

            double unitCost = line.getUnitCost() != null ? line.getUnitCost() : 0.0;
            line.setVarianceFinancialValue(Math.round((variance * unitCost) * 100.0) / 100.0);

            if (sub.getVarianceReasonCode() != null && !sub.getVarianceReasonCode().isBlank()) {
                line.setVarianceReasonCode(sub.getVarianceReasonCode().trim().toUpperCase());
            } else {
                line.setVarianceReasonCode(Math.abs(variance) < 0.001 ? "EXACT_MATCH" : "UNEXPLAINED_VARIANCE");
            }
            line.setOperatorRemarks(sub.getRemarks());
        }

        recalculateCountMetrics(order);
        order.setAssignedOperatorId(req.getOperatorId());

        boolean allLinesCounted = order.getLines().stream()
                .allMatch(l -> "COUNTED".equals(l.getLineStatus())
                        || "RECOUNTED".equals(l.getLineStatus())
                        || "APPROVED".equals(l.getLineStatus()));

        if (!allLinesCounted) {
            order.setStatus("IN_PROGRESS");
            return countRepository.save(order);
        }

        order.setSubmittedAt(now);

        // Check if every line's variance is within configured auto-approval tolerance
        boolean allWithinTolerance = order.getLines().stream().allMatch(l -> isWithinTolerance(order, l));

        if (allWithinTolerance) {
            return finalizeAndPostAdjustments(
                    tenantId, warehouseId, order, "AUTO_TOLERANCE_ENGINE", "Auto-approved within tolerance", true);
        }

        order.setStatus("PENDING_APPROVAL");
        CycleCountOrder saved = countRepository.save(order);

        outboxPublisher.recordEvent(
                tenantId,
                "CycleCountOrder",
                saved.getId(),
                "CYCLE_COUNT_SUBMITTED",
                INVENTORY_MOVEMENTS_TOPIC,
                Map.ofEntries(
                        Map.entry("tenantId", tenantId),
                        Map.entry("warehouseId", warehouseId),
                        Map.entry("countNumber", saved.getCountNumber()),
                        Map.entry("status", saved.getStatus()),
                        Map.entry("discrepancyLineCount", saved.getDiscrepancyLineCount()),
                        Map.entry("netVarianceQty", saved.getNetVarianceQty()),
                        Map.entry("inventoryAccuracyPct", saved.getInventoryAccuracyPct()),
                        Map.entry("submittedBy", req.getOperatorId())
                )
        );
        return saved;
    }

    /**
     * Supervisor review action:
     * - REQUEST_RECOUNT: sends discrepancy lines back to the floor for a blind second count
     * - APPROVE_AND_POST: unfreezes bins, posts variances to InventoryBalance & Ledger, and closes count
     * - REJECT_VARIANCE: unfreezes bins and closes count without modifying book inventory
     */
    @Transactional
    public CycleCountOrder reviewAndApprove(String countNumber, ApproveOrRecountRequest req) {
        String tenantId = TenantContext.getTenantId();
        String warehouseId = requireWarehouseId();

        CycleCountOrder order = getByCountNumber(countNumber);
        if ("APPROVED_AND_POSTED".equals(order.getStatus()) || "CANCELLED".equals(order.getStatus())) {
            throw new IllegalStateException("Cycle count is already closed: " + order.getStatus());
        }

        String decision = req.getDecision().trim().toUpperCase();

        if ("REQUEST_RECOUNT".equals(decision)) {
            List<Integer> targetLines = req.getLineNumbersToRecount();
            int flagged = 0;
            for (CycleCountLine line : order.getLines()) {
                boolean shouldRecount = (targetLines != null && !targetLines.isEmpty())
                        ? targetLines.contains(line.getLineNumber())
                        : (line.getVarianceQty() != null && Math.abs(line.getVarianceQty()) > 0.001);
                if (shouldRecount) {
                    line.setLineStatus("RECOUNT_REQUIRED");
                    flagged++;
                }
            }
            if (flagged == 0) {
                throw new IllegalArgumentException("No lines matched recount criteria");
            }
            if (req.getRecountAssignedOperatorId() != null && !req.getRecountAssignedOperatorId().isBlank()) {
                order.setAssignedOperatorId(req.getRecountAssignedOperatorId().trim());
            }
            order.setApprovalRemarks(req.getRemarks());
            order.setStatus("RECOUNT_REQUIRED");

            CycleCountOrder saved = countRepository.save(order);
            outboxPublisher.recordEvent(
                    tenantId,
                    "CycleCountOrder",
                    saved.getId(),
                    "CYCLE_COUNT_RECOUNT_REQUESTED",
                    INVENTORY_MOVEMENTS_TOPIC,
                    Map.ofEntries(
                            Map.entry("tenantId", tenantId),
                            Map.entry("warehouseId", warehouseId),
                            Map.entry("countNumber", saved.getCountNumber()),
                            Map.entry("recountLines", flagged),
                            Map.entry("requestedBy", req.getSupervisorId())
                    )
            );
            return saved;
        }

        if ("APPROVE_AND_POST".equals(decision)) {
            return finalizeAndPostAdjustments(
                    tenantId, warehouseId, order, req.getSupervisorId(), req.getRemarks(), true);
        }

        if ("REJECT_VARIANCE".equals(decision)) {
            return finalizeAndPostAdjustments(
                    tenantId, warehouseId, order, req.getSupervisorId(), req.getRemarks(), false);
        }

        throw new IllegalArgumentException("Unsupported supervisor decision: " + decision);
    }

    @Transactional
    public CycleCountOrder cancelCycleCount(String countNumber, String reason) {
        CycleCountOrder order = getByCountNumber(countNumber);
        if ("APPROVED_AND_POSTED".equals(order.getStatus())) {
            throw new IllegalStateException("Cannot cancel an already posted cycle count");
        }

        unfreezeFrozenLines(order, "CYCLE_COUNT_CANCELLED");
        order.setStatus("CANCELLED");
        order.setCancelReason(reason != null && !reason.isBlank() ? reason : "Cancelled by supervisor");
        return countRepository.save(order);
    }

    public CycleCountOrder getByCountNumber(String countNumber) {
        String tenantId = TenantContext.getTenantId();
        String warehouseId = requireWarehouseId();
        return countRepository.findByTenantIdAndWarehouseIdAndCountNumber(tenantId, warehouseId, countNumber)
                .orElseThrow(() -> new IllegalArgumentException("Cycle count not found: " + countNumber));
    }

    public List<CycleCountOrder> listCycleCounts(String status, String operatorId) {
        String tenantId = TenantContext.getTenantId();
        String warehouseId = requireWarehouseId();
        if (operatorId != null && !operatorId.isBlank()) {
            return countRepository.findByTenantIdAndWarehouseIdAndAssignedOperatorIdAndStatusIn(
                    tenantId, warehouseId, operatorId, List.of("OPEN", "IN_PROGRESS", "RECOUNT_REQUIRED"));
        }
        if (status != null && !status.isBlank()) {
            return countRepository.findByTenantIdAndWarehouseIdAndStatus(tenantId, warehouseId, status.toUpperCase());
        }
        return countRepository.findByTenantIdAndWarehouseId(tenantId, warehouseId);
    }

    // --- Helpers ---

    private CycleCountOrder finalizeAndPostAdjustments(
            String tenantId,
            String warehouseId,
            CycleCountOrder order,
            String approverId,
            String remarks,
            boolean postInventoryAdjustments) {

        // 1. Release any CYCLE_COUNT_FREEZE holds first so availableQty is unlocked
        unfreezeFrozenLines(order, "CYCLE_COUNT_COMPLETED_" + order.getCountNumber());

        // 2. Post non-zero variances to Module 10 InventoryBalance & Ledger
        for (CycleCountLine line : order.getLines()) {
            double variance = line.getVarianceQty() != null ? line.getVarianceQty() : 0.0;
            if (postInventoryAdjustments && Math.abs(variance) > 0.001) {
                inventoryService.applyCycleCountAdjustment(
                        order.getCountNumber(),
                        line.getLocationCode(),
                        line.getLpn(),
                        line.getSkuCode(),
                        line.getUom(),
                        line.getLotNumber(),
                        variance,
                        line.getVarianceReasonCode(),
                        approverId
                );
                line.setLineStatus("APPROVED");
            } else {
                line.setLineStatus(postInventoryAdjustments ? "APPROVED" : "REJECTED_NO_ADJUSTMENT");
            }
        }

        recalculateCountMetrics(order);
        order.setApprovedBySupervisorId(approverId);
        order.setApprovedAt(Instant.now());
        order.setApprovalRemarks(remarks);
        order.setStatus("APPROVED_AND_POSTED");

        CycleCountOrder saved = countRepository.save(order);

        outboxPublisher.recordEvent(
                tenantId,
                "CycleCountOrder",
                saved.getId(),
                "CYCLE_COUNT_POSTED",
                INVENTORY_MOVEMENTS_TOPIC,
                Map.ofEntries(
                        Map.entry("tenantId", tenantId),
                        Map.entry("warehouseId", warehouseId),
                        Map.entry("countNumber", saved.getCountNumber()),
                        Map.entry("countType", saved.getCountType()),
                        Map.entry("adjustmentsPosted", postInventoryAdjustments),
                        Map.entry("discrepancyLineCount", saved.getDiscrepancyLineCount()),
                        Map.entry("netVarianceQty", saved.getNetVarianceQty()),
                        Map.entry("inventoryAccuracyPct", saved.getInventoryAccuracyPct()),
                        Map.entry("approvedBy", approverId)
                )
        );
        return saved;
    }

    private void unfreezeFrozenLines(CycleCountOrder order, String reason) {
        if (!order.isFreezeBinsDuringCount()) {
            return;
        }
        for (CycleCountLine line : order.getLines()) {
            if (line.getFrozenQty() != null && line.getFrozenQty() > 0.0) {
                StockBlockRequest unblockReq = new StockBlockRequest();
                unblockReq.setLocationCode(line.getLocationCode());
                unblockReq.setLpn(line.getLpn());
                unblockReq.setSkuCode(line.getSkuCode());
                unblockReq.setLotNumber(line.getLotNumber());
                unblockReq.setQuantity(line.getFrozenQty());
                unblockReq.setReasonCode(reason);
                unblockReq.setOperatorId("CYCLE_COUNT_ENGINE");
                inventoryService.unblockStock(unblockReq);
                line.setFrozenQty(0.0);
            }
        }
    }

    private boolean isWithinTolerance(CycleCountOrder order, CycleCountLine line) {
        double absVar = Math.abs(line.getVarianceQty() != null ? line.getVarianceQty() : 0.0);
        if (absVar < 0.001) {
            return true;
        }
        double maxUnits = order.getAutoApproveMaxUnits() != null ? order.getAutoApproveMaxUnits() : 0.0;
        double maxPct = order.getAutoApproveTolerancePct() != null ? order.getAutoApproveTolerancePct() : 0.0;
        double linePct = line.getVariancePct() != null ? line.getVariancePct() : 100.0;

        return (maxUnits > 0.0 && absVar <= maxUnits) || (maxPct > 0.0 && linePct <= maxPct);
    }

    private void recalculateCountMetrics(CycleCountOrder order) {
        int counted = (int) order.getLines().stream()
                .filter(l -> l.getFinalCountedQty() != null)
                .count();
        int discrepancies = (int) order.getLines().stream()
                .filter(l -> l.getVarianceQty() != null && Math.abs(l.getVarianceQty()) > 0.001)
                .count();
        double totalSys = order.getLines().stream()
                .mapToDouble(l -> l.getSystemBookOnHandQty() != null ? l.getSystemBookOnHandQty() : 0.0)
                .sum();
        double totalCounted = order.getLines().stream()
                .mapToDouble(l -> l.getFinalCountedQty() != null ? l.getFinalCountedQty() : 0.0)
                .sum();
        double netVar = order.getLines().stream()
                .mapToDouble(l -> l.getVarianceQty() != null ? l.getVarianceQty() : 0.0)
                .sum();

        int totalLines = order.getLines().size();
        double accuracy = totalLines > 0
                ? ((double) (totalLines - discrepancies) / totalLines) * 100.0
                : 100.0;

        order.setTotalLines(totalLines);
        order.setCountedLines(counted);
        order.setDiscrepancyLineCount(discrepancies);
        order.setTotalSystemQty(Math.round(totalSys * 1000.0) / 1000.0);
        order.setTotalFinalCountedQty(Math.round(totalCounted * 1000.0) / 1000.0);
        order.setNetVarianceQty(Math.round(netVar * 1000.0) / 1000.0);
        order.setInventoryAccuracyPct(Math.round(accuracy * 100.0) / 100.0);
    }

    private String requireWarehouseId() {
        String wh = TenantContext.getWarehouseId();
        if (wh == null || wh.isBlank()) {
            throw new IllegalArgumentException("X-Warehouse-Id header is required");
        }
        return wh;
    }
}