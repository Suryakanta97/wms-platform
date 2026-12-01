package com.wms.picking.sorting.service;

import com.wms.common.outbox.OutboxPublisher;
import com.wms.common.tenant.TenantContext;
import com.wms.picking.execution.model.PickOrderSplit;
import com.wms.picking.execution.model.PickTask;
import com.wms.picking.execution.model.PickTaskLine;
import com.wms.picking.execution.repository.PickTaskRepository;
import com.wms.picking.sorting.dto.CreateSortSessionRequest;
import com.wms.picking.sorting.dto.ScanSortItemRequest;
import com.wms.picking.sorting.model.SortAllocationItem;
import com.wms.picking.sorting.model.SortChuteSummary;
import com.wms.picking.sorting.model.SortSession;
import com.wms.picking.sorting.repository.SortSessionRepository;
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
public class SortingService {

    private static final String OUTBOUND_PICKING_TOPIC = "wms.outbound.picking";
    private static final List<String> ACTIVE_SESSION_STATUSES = List.of("OPEN", "IN_PROGRESS");

    private final SortSessionRepository sortSessionRepository;
    private final PickTaskRepository pickTaskRepository;
    private final OutboxPublisher outboxPublisher;

    /**
     * Builds a SortSession from wave PickTasks, partitioning items into put-wall cubbies or lanes
     * by BY_ORDER, BY_DESTINATION, or BY_SKU.
     */
    @Transactional
    public SortSession createSortSession(CreateSortSessionRequest req) {
        String tenantId = TenantContext.getTenantId();
        String warehouseId = requireWarehouseId();

        Optional<SortSession> existingActive = sortSessionRepository
                .findFirstByTenantIdAndWarehouseIdAndWaveNumberAndStatusIn(
                        tenantId, warehouseId, req.getWaveNumber(), ACTIVE_SESSION_STATUSES);
        if (existingActive.isPresent()) {
            return existingActive.get();
        }

        List<PickTask> waveTasks = pickTaskRepository
                .findByTenantIdAndWarehouseIdAndWaveNumber(tenantId, warehouseId, req.getWaveNumber())
                .stream()
                .filter(t -> !"CANCELLED".equals(t.getStatus()))
                .filter(t -> req.getPickTaskNumbers() == null || req.getPickTaskNumbers().isEmpty()
                        || req.getPickTaskNumbers().contains(t.getPickTaskNumber()))
                .toList();

        if (waveTasks.isEmpty()) {
            throw new IllegalStateException("No active pick tasks found for wave: " + req.getWaveNumber());
        }

        String sortMode = req.getSortMode() != null ? req.getSortMode().trim().toUpperCase() : "BY_ORDER";
        String putWallId = (req.getPutWallOrSorterId() != null && !req.getPutWallOrSorterId().isBlank())
                ? req.getPutWallOrSorterId().trim()
                : "PUTWALL-01";
        String packStation = (req.getPackStationCode() != null && !req.getPackStationCode().isBlank())
                ? req.getPackStationCode().trim()
                : "PACK-STN-01";

        Map<String, SortChuteSummary> chuteMap = new LinkedHashMap<>();
        List<SortAllocationItem> sortItems = new ArrayList<>();
        List<String> includedPickTasks = new ArrayList<>();
        int itemSeq = 1;
        int chuteSeq = 1;
        double totalExpectedUnits = 0.0;

        for (PickTask task : waveTasks) {
            includedPickTasks.add(task.getPickTaskNumber());
            String destinationCode = task.getStagingOrPackLocationCode() != null
                    ? task.getStagingOrPackLocationCode()
                    : "STAGE-OUT-01";

            for (PickTaskLine line : task.getLines()) {
                if ("CANCELLED".equals(line.getLineStatus())) {
                    continue;
                }

                String sourceTote = (line.getTargetToteOrLpn() != null && !line.getTargetToteOrLpn().isBlank())
                        ? line.getTargetToteOrLpn()
                        : (task.getCartOrEquipmentId() != null ? task.getCartOrEquipmentId() : "TOTE-" + task.getPickTaskNumber());

                List<PickOrderSplit> splits = line.getOrderSplits();
                if (splits != null && !splits.isEmpty()) {
                    for (PickOrderSplit split : splits) {
                        double qty = (split.getPickedQty() != null && split.getPickedQty() > 0.0)
                                ? split.getPickedQty()
                                : split.getRequiredQty();
                        if (qty <= 0.0) {
                            continue;
                        }

                        String groupKey = resolveGroupKey(
                                sortMode, split.getOrderNumber(), destinationCode, line.getSkuCode(), line.getLotNumber());
                        SortChuteSummary chute = getOrAssignChute(
                                chuteMap, putWallId, chuteSeq, groupKey,
                                split.getOrderNumber(), split.getCustomerCode(), destinationCode, line.getSkuCode());
                        if (chuteMap.size() >= chuteSeq) {
                            chuteSeq = chuteMap.size() + 1;
                        }

                        chute.setTotalExpectedQty(Math.round((chute.getTotalExpectedQty() + qty) * 1000.0) / 1000.0);
                        totalExpectedUnits += qty;

                        sortItems.add(SortAllocationItem.builder()
                                .itemLineNumber(itemSeq++)
                                .sortGroupKey(groupKey)
                                .assignedChuteCode(chute.getChuteCode())
                                .pickTaskNumber(task.getPickTaskNumber())
                                .sourceToteOrLpn(sourceTote)
                                .allocationNumber(split.getAllocationNumber())
                                .orderNumber(split.getOrderNumber())
                                .orderLineNumber(split.getOrderLineNumber())
                                .customerCode(split.getCustomerCode())
                                .destinationCode(destinationCode)
                                .skuCode(line.getSkuCode())
                                .uom(line.getUom())
                                .lotNumber(line.getLotNumber())
                                .expectedQty(qty)
                                .sortedQty(0.0)
                                .itemStatus("PENDING")
                                .build());
                    }
                } else {
                    double qty = (line.getPickedQty() != null && line.getPickedQty() > 0.0)
                            ? line.getPickedQty()
                            : line.getTargetQty();
                    if (qty <= 0.0) {
                        continue;
                    }

                    String groupKey = resolveGroupKey(
                            sortMode, line.getOrderNumber(), destinationCode, line.getSkuCode(), line.getLotNumber());
                    SortChuteSummary chute = getOrAssignChute(
                            chuteMap, putWallId, chuteSeq, groupKey,
                            line.getOrderNumber(), line.getCustomerCode(), destinationCode, line.getSkuCode());
                    if (chuteMap.size() >= chuteSeq) {
                        chuteSeq = chuteMap.size() + 1;
                    }

                    chute.setTotalExpectedQty(Math.round((chute.getTotalExpectedQty() + qty) * 1000.0) / 1000.0);
                    totalExpectedUnits += qty;

                    sortItems.add(SortAllocationItem.builder()
                            .itemLineNumber(itemSeq++)
                            .sortGroupKey(groupKey)
                            .assignedChuteCode(chute.getChuteCode())
                            .pickTaskNumber(task.getPickTaskNumber())
                            .sourceToteOrLpn(sourceTote)
                            .orderNumber(line.getOrderNumber())
                            .orderLineNumber(line.getOrderLineNumber())
                            .customerCode(line.getCustomerCode())
                            .destinationCode(destinationCode)
                            .skuCode(line.getSkuCode())
                            .uom(line.getUom())
                            .lotNumber(line.getLotNumber())
                            .expectedQty(qty)
                            .sortedQty(0.0)
                            .itemStatus("PENDING")
                            .build());
                }
            }
        }

        if (sortItems.isEmpty()) {
            throw new IllegalStateException("No sortable picked quantities found for wave: " + req.getWaveNumber());
        }

        String sessionNumber = (req.getSessionNumber() != null && !req.getSessionNumber().isBlank())
                ? req.getSessionNumber()
                : "SRT-" + UUID.randomUUID().toString().substring(0, 8).toUpperCase();

        sortSessionRepository.findByTenantIdAndWarehouseIdAndSessionNumber(tenantId, warehouseId, sessionNumber)
                .ifPresent(existing -> {
                    throw new IllegalArgumentException("Sort session already exists: " + sessionNumber);
                });

        PickTask sampleTask = waveTasks.getFirst();

        SortSession session = new SortSession();
        session.setTenantId(tenantId);
        session.setWarehouseId(warehouseId);
        session.setSessionNumber(sessionNumber);
        session.setSortMode(sortMode);
        session.setPutWallOrSorterId(putWallId);
        session.setWaveNumber(req.getWaveNumber());
        session.setPickTaskNumbers(includedPickTasks);
        session.setOwnerCustomerCode(req.getOwnerCustomerCode() != null ? req.getOwnerCustomerCode() : sampleTask.getOwnerCustomerCode());
        session.setPriority(sampleTask.getPriority() != null ? sampleTask.getPriority() : "NORMAL");
        session.setPackStationCode(packStation);
        session.setTotalExpectedUnits(Math.round(totalExpectedUnits * 1000.0) / 1000.0);
        session.setTotalSortedUnits(0.0);
        session.setChutes(new ArrayList<>(chuteMap.values()));
        session.setItems(sortItems);
        session.setAssignedOperatorId(req.getAssignedOperatorId());
        session.setStatus("OPEN");
        session.setCustomAttributes(req.getCustomAttributes());

        SortSession saved = sortSessionRepository.save(session);

        outboxPublisher.recordEvent(
                tenantId,
                "SortSession",
                saved.getId(),
                "SORT_SESSION_CREATED",
                OUTBOUND_PICKING_TOPIC,
                Map.ofEntries(
                        Map.entry("tenantId", tenantId),
                        Map.entry("warehouseId", warehouseId),
                        Map.entry("sessionNumber", saved.getSessionNumber()),
                        Map.entry("waveNumber", saved.getWaveNumber()),
                        Map.entry("sortMode", saved.getSortMode()),
                        Map.entry("chuteCount", saved.getChutes().size()),
                        Map.entry("totalExpectedUnits", saved.getTotalExpectedUnits())
                )
        );
        return saved;
    }

    /**
     * RF Put-Wall / Sorter scan confirmation:
     * Validates incoming tote, SKU, and destination cubby/chute barcode, increments sorted quantities,
     * and emits ORDER_SORTED_READY_FOR_PACK as soon as a cubby reaches 100% completion.
     */
    @Transactional
    public SortSession scanAndSortItem(String sessionNumber, ScanSortItemRequest req) {
        String tenantId = TenantContext.getTenantId();
        String warehouseId = requireWarehouseId();

        SortSession session = getBySessionNumber(sessionNumber);
        if ("COMPLETED".equals(session.getStatus()) || "CANCELLED".equals(session.getStatus())) {
            throw new IllegalStateException("Sort session is closed with status: " + session.getStatus());
        }

        String scannedTote = req.getScannedSourceToteLpn().trim();
        String scannedSku = req.getScannedSkuCode().trim();
        String scannedChute = req.getScannedChuteCode().trim();

        SortChuteSummary targetChute = session.getChutes().stream()
                .filter(c -> c.getChuteCode().equalsIgnoreCase(scannedChute))
                .findFirst()
                .orElseThrow(() -> new IllegalArgumentException(
                        "Invalid chute scan: " + scannedChute + " does not belong to sort session " + sessionNumber));

        List<SortAllocationItem> matchingItems = session.getItems().stream()
                .filter(i -> !"SORTED".equals(i.getItemStatus()))
                .filter(i -> i.getAssignedChuteCode().equalsIgnoreCase(scannedChute))
                .filter(i -> i.getSourceToteOrLpn().equalsIgnoreCase(scannedTote))
                .filter(i -> i.getSkuCode().equalsIgnoreCase(scannedSku))
                .toList();

        if (matchingItems.isEmpty()) {
            throw new IllegalArgumentException(String.format(
                    "No open sort item found for tote=%s, sku=%s in chute=%s",
                    scannedTote, scannedSku, scannedChute
            ));
        }

        double totalRemainingInChute = matchingItems.stream()
                .mapToDouble(i -> Math.max(0.0, i.getExpectedQty() - i.getSortedQty()))
                .sum();

        if (req.getSortedQty() > totalRemainingInChute + 0.001) {
            throw new IllegalArgumentException(String.format(
                    "Over-sort blocked: scanned %.2f exceeds remaining expected qty %.2f for SKU %s in chute %s",
                    req.getSortedQty(), totalRemainingInChute, scannedSku, scannedChute
            ));
        }

        double remainingToApply = req.getSortedQty();
        Instant now = Instant.now();

        for (SortAllocationItem item : matchingItems) {
            if (remainingToApply <= 0.001) {
                break;
            }
            double itemOpen = Math.max(0.0, item.getExpectedQty() - item.getSortedQty());
            double applyNow = Math.min(remainingToApply, itemOpen);

            item.setSortedQty(Math.round((item.getSortedQty() + applyNow) * 1000.0) / 1000.0);
            item.setItemStatus((item.getSortedQty() + 0.001 >= item.getExpectedQty()) ? "SORTED" : "PARTIALLY_SORTED");
            item.setLastSortedAt(now);
            remainingToApply -= applyNow;
        }

        if (req.getOutboundPackToteLpn() != null && !req.getOutboundPackToteLpn().isBlank()) {
            targetChute.setOutboundPackToteLpn(req.getOutboundPackToteLpn().trim());
        } else if (targetChute.getOutboundPackToteLpn() == null || targetChute.getOutboundPackToteLpn().isBlank()) {
            targetChute.setOutboundPackToteLpn("PACK-TOTE-" + targetChute.getChuteCode());
        }

        boolean wasChuteReady = "READY_FOR_PACKING".equals(targetChute.getChuteStatus());
        double updatedChuteSorted = Math.round((targetChute.getTotalSortedQty() + req.getSortedQty()) * 1000.0) / 1000.0;
        targetChute.setTotalSortedQty(updatedChuteSorted);

        if (updatedChuteSorted + 0.001 >= targetChute.getTotalExpectedQty()) {
            targetChute.setChuteStatus("READY_FOR_PACKING");
            targetChute.setCompletedAt(now);
        } else {
            targetChute.setChuteStatus("SORTING");
        }

        if (session.getStartedAt() == null) {
            session.setStartedAt(now);
        }
        session.setAssignedOperatorId(req.getOperatorId());
        double totalSessionSorted = session.getItems().stream()
                .mapToDouble(i -> i.getSortedQty() != null ? i.getSortedQty() : 0.0)
                .sum();
        session.setTotalSortedUnits(Math.round(totalSessionSorted * 1000.0) / 1000.0);

        boolean allItemsSorted = session.getItems().stream()
                .allMatch(i -> "SORTED".equals(i.getItemStatus()));
        session.setStatus(allItemsSorted ? "COMPLETED" : "IN_PROGRESS");
        if (allItemsSorted) {
            session.setCompletedAt(now);
        }

        SortSession saved = sortSessionRepository.save(session);

        // Emit ORDER_SORTED_READY_FOR_PACK as soon as this cubby reaches 100% completion
        if (!wasChuteReady && "READY_FOR_PACKING".equals(targetChute.getChuteStatus())) {
            outboxPublisher.recordEvent(
                    tenantId,
                    "SortSession",
                    saved.getId() + ":" + targetChute.getChuteCode(),
                    "ORDER_SORTED_READY_FOR_PACK",
                    OUTBOUND_PICKING_TOPIC,
                    Map.ofEntries(
                            Map.entry("tenantId", tenantId),
                            Map.entry("warehouseId", warehouseId),
                            Map.entry("sessionNumber", saved.getSessionNumber()),
                            Map.entry("waveNumber", saved.getWaveNumber()),
                            Map.entry("chuteCode", targetChute.getChuteCode()),
                            Map.entry("sortGroupKey", targetChute.getSortGroupKey()),
                            Map.entry("orderNumber", String.valueOf(targetChute.getOrderNumber())),
                            Map.entry("customerCode", String.valueOf(targetChute.getCustomerCode())),
                            Map.entry("outboundPackToteLpn", targetChute.getOutboundPackToteLpn()),
                            Map.entry("packStationCode", saved.getPackStationCode()),
                            Map.entry("sortedUnits", targetChute.getTotalSortedQty())
                    )
            );
        }

        if (allItemsSorted) {
            outboxPublisher.recordEvent(
                    tenantId,
                    "SortSession",
                    saved.getId(),
                    "SORT_SESSION_COMPLETED",
                    OUTBOUND_PICKING_TOPIC,
                    Map.ofEntries(
                            Map.entry("tenantId", tenantId),
                            Map.entry("warehouseId", warehouseId),
                            Map.entry("sessionNumber", saved.getSessionNumber()),
                            Map.entry("waveNumber", saved.getWaveNumber()),
                            Map.entry("sortMode", saved.getSortMode()),
                            Map.entry("totalSortedUnits", saved.getTotalSortedUnits()),
                            Map.entry("completedBy", req.getOperatorId())
                    )
            );
        }

        return saved;
    }

    @Transactional
    public SortSession cancelSession(String sessionNumber, String reason) {
        SortSession session = getBySessionNumber(sessionNumber);
        if ("COMPLETED".equals(session.getStatus())) {
            throw new IllegalStateException("Cannot cancel an already COMPLETED sort session");
        }
        session.setStatus("CANCELLED");
        session.setCancelReason(reason != null ? reason : "Cancelled by supervisor");
        return sortSessionRepository.save(session);
    }

    public SortSession getBySessionNumber(String sessionNumber) {
        String tenantId = TenantContext.getTenantId();
        String warehouseId = requireWarehouseId();
        return sortSessionRepository.findByTenantIdAndWarehouseIdAndSessionNumber(tenantId, warehouseId, sessionNumber)
                .orElseThrow(() -> new IllegalArgumentException("Sort session not found: " + sessionNumber));
    }

    public List<SortSession> listSessions(String status, String waveNumber) {
        String tenantId = TenantContext.getTenantId();
        String warehouseId = requireWarehouseId();
        if (waveNumber != null && !waveNumber.isBlank()) {
            return sortSessionRepository.findByTenantIdAndWarehouseIdAndWaveNumber(tenantId, warehouseId, waveNumber)
                    .map(List::of)
                    .orElse(List.of());
        }
        if (status != null && !status.isBlank()) {
            return sortSessionRepository.findByTenantIdAndWarehouseIdAndStatus(tenantId, warehouseId, status.toUpperCase());
        }
        return sortSessionRepository.findByTenantIdAndWarehouseId(tenantId, warehouseId);
    }

    private String resolveGroupKey(
            String sortMode, String orderNumber, String destinationCode, String skuCode, String lotNumber) {
        return switch (sortMode) {
            case "BY_DESTINATION" -> destinationCode != null ? destinationCode : "DEST-DEFAULT";
            case "BY_SKU" -> skuCode + "|" + (lotNumber != null ? lotNumber : "NONE");
            default -> orderNumber != null ? orderNumber : "ORD-DEFAULT";
        };
    }

    private SortChuteSummary getOrAssignChute(
            Map<String, SortChuteSummary> chuteMap,
            String putWallId,
            int nextChuteIndex,
            String groupKey,
            String orderNumber,
            String customerCode,
            String destinationCode,
            String skuCode) {

        return chuteMap.computeIfAbsent(groupKey, k -> SortChuteSummary.builder()
                .chuteCode(String.format("%s-CHUTE-%02d", putWallId, nextChuteIndex))
                .sortGroupKey(groupKey)
                .orderNumber(orderNumber)
                .customerCode(customerCode)
                .destinationCode(destinationCode)
                .skuCode(skuCode)
                .totalExpectedQty(0.0)
                .totalSortedQty(0.0)
                .chuteStatus("OPEN")
                .build());
    }

    private String requireWarehouseId() {
        String wh = TenantContext.getWarehouseId();
        if (wh == null || wh.isBlank()) {
            throw new IllegalArgumentException("X-Warehouse-Id header is required");
        }
        return wh;
    }
}