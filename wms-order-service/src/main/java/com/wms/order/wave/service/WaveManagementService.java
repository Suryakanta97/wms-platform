package com.wms.order.wave.service;

import com.wms.common.outbox.OutboxPublisher;
import com.wms.common.tenant.TenantContext;
import com.wms.order.allocation.model.OrderAllocation;
import com.wms.order.allocation.repository.OrderAllocationRepository;
import com.wms.order.sales.model.SalesOrder;
import com.wms.order.sales.service.SalesOrderService;
import com.wms.order.wave.dto.AutoPlanWaveRequest;
import com.wms.order.wave.dto.CreateWaveRequest;
import com.wms.order.wave.dto.WaveReleaseRequest;
import com.wms.order.wave.model.PickWave;
import com.wms.order.wave.repository.PickWaveRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

@Service
@RequiredArgsConstructor
public class WaveManagementService {

    private static final String OUTBOUND_ORDERS_TOPIC = "wms.outbound.orders";

    private final PickWaveRepository waveRepository;
    private final SalesOrderService salesOrderService;
    private final OrderAllocationRepository allocationRepository;
    private final OutboxPublisher outboxPublisher;

    /**
     * Creates a wave from an explicit list of allocated Sales Orders.
     */
    @Transactional
    public PickWave createWave(CreateWaveRequest req) {
        String tenantId = TenantContext.getTenantId();
        String warehouseId = requireWarehouseId();

        String waveNumber = (req.getWaveNumber() != null && !req.getWaveNumber().isBlank())
                ? req.getWaveNumber()
                : "WAVE-" + UUID.randomUUID().toString().substring(0, 8).toUpperCase();

        waveRepository.findByTenantIdAndWarehouseIdAndWaveNumber(tenantId, warehouseId, waveNumber)
                .ifPresent(existing -> {
                    throw new IllegalArgumentException("Wave already exists: " + waveNumber);
                });

        Set<String> uniqueOrders = new LinkedHashSet<>(req.getOrderNumbers());
        if (uniqueOrders.isEmpty()) {
            throw new IllegalArgumentException("At least one orderNumber is required to create a wave");
        }

        List<SalesOrder> validatedOrders = new ArrayList<>();
        int totalLines = 0;
        double totalAllocatedUnits = 0.0;

        for (String orderNumber : uniqueOrders) {
            SalesOrder order = salesOrderService.getByOrderNumber(orderNumber);
            validateOrderEligibleForWave(order);

            List<OrderAllocation> orderAllocs = allocationRepository
                    .findByTenantIdAndWarehouseIdAndOrderNumberAndStatus(tenantId, warehouseId, orderNumber, "RESERVED");
            if (orderAllocs.isEmpty()) {
                throw new IllegalStateException("Order " + orderNumber + " has no RESERVED allocations to wave");
            }

            totalLines += order.getLines().size();
            totalAllocatedUnits += orderAllocs.stream()
                    .mapToDouble(a -> a.getAllocatedQty() != null ? a.getAllocatedQty() : 0.0)
                    .sum();
            validatedOrders.add(order);
        }

        String stagingDock = (req.getStagingDockCode() != null && !req.getStagingDockCode().isBlank())
                ? req.getStagingDockCode()
                : "STAGE-OUT-01";

        for (SalesOrder order : validatedOrders) {
            salesOrderService.assignWave(order.getOrderNumber(), waveNumber, stagingDock);
        }

        PickWave wave = new PickWave();
        wave.setTenantId(tenantId);
        wave.setWarehouseId(warehouseId);
        wave.setWaveNumber(waveNumber);
        wave.setWaveType(req.getWaveType() != null ? req.getWaveType().toUpperCase() : "BATCH_PICK");
        wave.setOwnerCustomerCode(req.getOwnerCustomerCode());
        wave.setCarrierCode(req.getCarrierCode());
        wave.setRouteCode(req.getRouteCode());
        wave.setPriority(req.getPriority() != null ? req.getPriority().toUpperCase() : "NORMAL");
        wave.setStagingDockCode(stagingDock);
        wave.setOrderNumbers(new ArrayList<>(uniqueOrders));
        wave.setTotalOrderCount(validatedOrders.size());
        wave.setTotalLineCount(totalLines);
        wave.setTotalAllocatedUnits(Math.round(totalAllocatedUnits * 1000.0) / 1000.0);
        wave.setPlannedByOperatorId(req.getOperatorId());
        wave.setStatus("PLANNED");
        wave.setCustomAttributes(req.getCustomAttributes());

        PickWave saved = waveRepository.save(wave);

        outboxPublisher.recordEvent(
                tenantId,
                "PickWave",
                saved.getId(),
                "WAVE_CREATED",
                OUTBOUND_ORDERS_TOPIC,
                Map.ofEntries(
                        Map.entry("tenantId", tenantId),
                        Map.entry("warehouseId", warehouseId),
                        Map.entry("waveNumber", saved.getWaveNumber()),
                        Map.entry("waveType", saved.getWaveType()),
                        Map.entry("orderCount", saved.getTotalOrderCount()),
                        Map.entry("totalAllocatedUnits", saved.getTotalAllocatedUnits()),
                        Map.entry("stagingDockCode", saved.getStagingDockCode())
                )
        );

        if (req.isReleaseImmediately()) {
            WaveReleaseRequest releaseReq = new WaveReleaseRequest();
            releaseReq.setOperatorId(req.getOperatorId());
            releaseReq.setStagingDockCode(stagingDock);
            return releaseWave(saved.getWaveNumber(), releaseReq);
        }

        return saved;
    }

    /**
     * Automatically selects eligible ALLOCATED / PARTIALLY_ALLOCATED orders matching carrier, route,
     * priority, SLA cutoff, and capacity limits, and consolidates them into a new PickWave.
     */
    @Transactional
    public PickWave autoPlanWave(AutoPlanWaveRequest req) {
        String tenantId = TenantContext.getTenantId();
        String warehouseId = requireWarehouseId();

        List<SalesOrder> candidates = salesOrderService.listOrders(null, null, null).stream()
                .filter(o -> o.getWaveId() == null || o.getWaveId().isBlank())
                .filter(o -> "ALLOCATED".equals(o.getStatus()) || "PARTIALLY_ALLOCATED".equals(o.getStatus()))
                .filter(o -> req.getOwnerCustomerCode() == null || req.getOwnerCustomerCode().isBlank()
                        || req.getOwnerCustomerCode().equalsIgnoreCase(o.getOwnerCustomerCode()))
                .filter(o -> req.getCarrierCode() == null || req.getCarrierCode().isBlank()
                        || req.getCarrierCode().equalsIgnoreCase(o.getCarrierCode()))
                .filter(o -> req.getRouteCode() == null || req.getRouteCode().isBlank()
                        || req.getRouteCode().equalsIgnoreCase(o.getRouteCode()))
                .filter(o -> req.getPriority() == null || req.getPriority().isBlank()
                        || req.getPriority().equalsIgnoreCase(o.getPriority()))
                .filter(o -> req.getOrderType() == null || req.getOrderType().isBlank()
                        || req.getOrderType().equalsIgnoreCase(o.getOrderType()))
                .filter(o -> req.getSlaCutoffBefore() == null
                        || (o.getSlaCutoffAt() != null && !o.getSlaCutoffAt().isAfter(req.getSlaCutoffBefore())))
                .sorted(Comparator
                        .comparingInt((SalesOrder o) -> priorityRank(o.getPriority()))
                        .thenComparing(o -> o.getSlaCutoffAt() != null ? o.getSlaCutoffAt() : Instant.MAX))
                .toList();

        if (candidates.isEmpty()) {
            throw new IllegalStateException("No un-waved ALLOCATED orders matched the wave planning criteria");
        }

        int maxOrders = req.getMaxOrders() != null && req.getMaxOrders() > 0 ? req.getMaxOrders() : 25;
        double maxUnits = req.getMaxUnits() != null && req.getMaxUnits() > 0 ? req.getMaxUnits() : 1000.0;

        List<String> selectedOrderNumbers = new ArrayList<>();
        double accumulatedUnits = 0.0;

        for (SalesOrder order : candidates) {
            if (selectedOrderNumbers.size() >= maxOrders) {
                break;
            }
            double orderReservedUnits = allocationRepository
                    .findByTenantIdAndWarehouseIdAndOrderNumberAndStatus(tenantId, warehouseId, order.getOrderNumber(), "RESERVED")
                    .stream()
                    .mapToDouble(a -> a.getAllocatedQty() != null ? a.getAllocatedQty() : 0.0)
                    .sum();

            if (orderReservedUnits <= 0.0) {
                continue;
            }
            if (!selectedOrderNumbers.isEmpty() && (accumulatedUnits + orderReservedUnits) > maxUnits) {
                continue;
            }
            selectedOrderNumbers.add(order.getOrderNumber());
            accumulatedUnits += orderReservedUnits;
        }

        if (selectedOrderNumbers.isEmpty()) {
            throw new IllegalStateException("Eligible orders exceeded wave unit capacity or lacked RESERVED stock");
        }

        CreateWaveRequest createReq = new CreateWaveRequest();
        createReq.setWaveNumber(req.getWaveNumber());
        createReq.setWaveType(req.getWaveType());
        createReq.setOwnerCustomerCode(req.getOwnerCustomerCode());
        createReq.setCarrierCode(req.getCarrierCode());
        createReq.setRouteCode(req.getRouteCode());
        createReq.setPriority(req.getPriority() != null ? req.getPriority() : "HIGH");
        createReq.setStagingDockCode(req.getStagingDockCode());
        createReq.setOrderNumbers(selectedOrderNumbers);
        createReq.setReleaseImmediately(req.isReleaseImmediately());
        createReq.setOperatorId(req.getOperatorId());
        createReq.setCustomAttributes(req.getCustomAttributes());

        return createWave(createReq);
    }

    /**
     * Releases a PLANNED wave to the warehouse floor:
     * Transitions all RESERVED allocations to RELEASED_TO_PICK and emits WAVE_RELEASED
     * with full pick-line coordinates so Module 15 (wms-picking-service) generates pick tasks.
     */
    @Transactional
    public PickWave releaseWave(String waveNumber, WaveReleaseRequest req) {
        String tenantId = TenantContext.getTenantId();
        String warehouseId = requireWarehouseId();

        PickWave wave = getByWaveNumber(waveNumber);
        if (!"PLANNED".equals(wave.getStatus())) {
            throw new IllegalStateException("Only PLANNED waves can be released. Current status: " + wave.getStatus());
        }

        String effectiveDock = (req != null && req.getStagingDockCode() != null && !req.getStagingDockCode().isBlank())
                ? req.getStagingDockCode()
                : wave.getStagingDockCode();
        String operatorId = (req != null && req.getOperatorId() != null) ? req.getOperatorId() : "WAVE_SUPERVISOR";

        List allocationPayloads = new ArrayList<>();
        Instant now = Instant.now();

        for (String orderNumber : wave.getOrderNumbers()) {
            salesOrderService.assignWave(orderNumber, waveNumber, effectiveDock);

            List<OrderAllocation> reservedAllocs = allocationRepository
                    .findByTenantIdAndWarehouseIdAndOrderNumberAndStatus(tenantId, warehouseId, orderNumber, "RESERVED");

            for (OrderAllocation alloc : reservedAllocs) {
                alloc.setStatus("RELEASED_TO_PICK");
                alloc.setReleasedAt(now);
                allocationRepository.save(alloc);

                allocationPayloads.add(Map.ofEntries(
                        Map.entry("allocationNumber", alloc.getAllocationNumber()),
                        Map.entry("orderNumber", alloc.getOrderNumber()),
                        Map.entry("lineNumber", alloc.getLineNumber()),
                        Map.entry("customerCode", String.valueOf(alloc.getCustomerCode())),
                        Map.entry("skuCode", alloc.getSkuCode()),
                        Map.entry("uom", alloc.getUom()),
                        Map.entry("locationCode", alloc.getLocationCode()),
                        Map.entry("lpn", alloc.getLpn()),
                        Map.entry("lotNumber", String.valueOf(alloc.getLotNumber())),
                        Map.entry("allocatedQty", alloc.getAllocatedQty())
                ));
            }
        }

        if (allocationPayloads.isEmpty()) {
            throw new IllegalStateException("Wave " + waveNumber + " contains zero RESERVED allocations to release");
        }

        wave.setStagingDockCode(effectiveDock);
        wave.setReleasedByOperatorId(operatorId);
        wave.setReleasedAt(now);
        wave.setTotalPickTaskCount(allocationPayloads.size());
        wave.setStatus("RELEASED");

        PickWave saved = waveRepository.save(wave);

        outboxPublisher.recordEvent(
                tenantId,
                "PickWave",
                saved.getId(),
                "WAVE_RELEASED",
                OUTBOUND_ORDERS_TOPIC,
                Map.ofEntries(
                        Map.entry("tenantId", tenantId),
                        Map.entry("warehouseId", warehouseId),
                        Map.entry("waveNumber", saved.getWaveNumber()),
                        Map.entry("waveType", saved.getWaveType()),
                        Map.entry("priority", saved.getPriority()),
                        Map.entry("stagingDockCode", saved.getStagingDockCode()),
                        Map.entry("orderNumbers", saved.getOrderNumbers()),
                        Map.entry("allocations", allocationPayloads),
                        Map.entry("releasedBy", operatorId)
                )
        );
        return saved;
    }

    /**
     * Cancels a wave that has not yet been picked, reverting orders and allocations back to pre-wave state.
     */
    @Transactional
    public PickWave cancelWave(String waveNumber, String reason) {
        String tenantId = TenantContext.getTenantId();
        String warehouseId = requireWarehouseId();

        PickWave wave = getByWaveNumber(waveNumber);
        if ("PICKING_IN_PROGRESS".equals(wave.getStatus()) || "COMPLETED".equals(wave.getStatus())) {
            throw new IllegalStateException("Cannot cancel wave in status: " + wave.getStatus());
        }

        for (String orderNumber : wave.getOrderNumbers()) {
            salesOrderService.clearWave(orderNumber);

            List<OrderAllocation> releasedAllocs = allocationRepository
                    .findByTenantIdAndWarehouseIdAndOrderNumberAndStatus(tenantId, warehouseId, orderNumber, "RELEASED_TO_PICK");
            for (OrderAllocation alloc : releasedAllocs) {
                alloc.setStatus("RESERVED");
                alloc.setReleasedAt(null);
                allocationRepository.save(alloc);
            }
        }

        wave.setStatus("CANCELLED");
        wave.setCancelReason(reason != null ? reason : "Wave cancelled by supervisor");
        PickWave saved = waveRepository.save(wave);

        outboxPublisher.recordEvent(
                tenantId,
                "PickWave",
                saved.getId(),
                "WAVE_CANCELLED",
                OUTBOUND_ORDERS_TOPIC,
                Map.ofEntries(
                        Map.entry("tenantId", tenantId),
                        Map.entry("warehouseId", warehouseId),
                        Map.entry("waveNumber", saved.getWaveNumber()),
                        Map.entry("reason", saved.getCancelReason())
                )
        );
        return saved;
    }

    public PickWave getByWaveNumber(String waveNumber) {
        String tenantId = TenantContext.getTenantId();
        String warehouseId = requireWarehouseId();
        return waveRepository.findByTenantIdAndWarehouseIdAndWaveNumber(tenantId, warehouseId, waveNumber)
                .orElseThrow(() -> new IllegalArgumentException("Wave not found: " + waveNumber));
    }

    public List<PickWave> listWaves(String status) {
        String tenantId = TenantContext.getTenantId();
        String warehouseId = requireWarehouseId();
        if (status != null && !status.isBlank()) {
            return waveRepository.findByTenantIdAndWarehouseIdAndStatus(tenantId, warehouseId, status.toUpperCase());
        }
        return waveRepository.findByTenantIdAndWarehouseId(tenantId, warehouseId);
    }

    private void validateOrderEligibleForWave(SalesOrder order) {
        if (order.getWaveId() != null && !order.getWaveId().isBlank()) {
            throw new IllegalStateException(
                    "Order " + order.getOrderNumber() + " is already assigned to wave " + order.getWaveId());
        }
        if (!"ALLOCATED".equals(order.getStatus()) && !"PARTIALLY_ALLOCATED".equals(order.getStatus())) {
            throw new IllegalStateException(
                    "Order " + order.getOrderNumber() + " must be ALLOCATED before waving. Current: " + order.getStatus());
        }
    }

    private int priorityRank(String priority) {
        if (priority == null) return 9;
        return switch (priority.toUpperCase()) {
            case "SAME_DAY" -> 1;
            case "URGENT" -> 2;
            case "HIGH" -> 3;
            case "NORMAL" -> 4;
            default -> 5;
        };
    }

    private String requireWarehouseId() {
        String wh = TenantContext.getWarehouseId();
        if (wh == null || wh.isBlank()) {
            throw new IllegalArgumentException("X-Warehouse-Id header is required");
        }
        return wh;
    }
}