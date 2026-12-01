package com.wms.order.allocation.service;

import com.wms.common.outbox.OutboxPublisher;
import com.wms.common.tenant.TenantContext;
import com.wms.order.allocation.client.AllocationIntegrationClient;
import com.wms.order.allocation.client.AllocationIntegrationClient.RuleStrategyResult;
import com.wms.order.allocation.client.AllocationIntegrationClient.StockCandidate;
import com.wms.order.allocation.dto.AllocateOrderRequest;
import com.wms.order.allocation.dto.AllocationExecutionResult;
import com.wms.order.allocation.model.OrderAllocation;
import com.wms.order.allocation.repository.OrderAllocationRepository;
import com.wms.order.sales.model.SalesOrder;
import com.wms.order.sales.model.SalesOrderLine;
import com.wms.order.sales.service.SalesOrderService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

@Slf4j
@Service
@RequiredArgsConstructor
public class AllocationEngineService {

    private static final String OUTBOUND_ORDERS_TOPIC = "wms.outbound.orders";

    private final OrderAllocationRepository allocationRepository;
    private final SalesOrderService salesOrderService;
    private final AllocationIntegrationClient integrationClient;
    private final OutboxPublisher outboxPublisher;

    @Transactional
    public AllocationExecutionResult allocateOrder(String orderNumber, AllocateOrderRequest req) {
        String tenantId = TenantContext.getTenantId();
        String warehouseId = requireWarehouseId();

        AllocateOrderRequest effectiveReq = req != null ? req : new AllocateOrderRequest();
        SalesOrder order = salesOrderService.getByOrderNumber(orderNumber);

        if ("ON_HOLD".equals(order.getStatus()) || "CANCELLED".equals(order.getStatus()) || "SHIPPED".equals(order.getStatus())) {
            throw new IllegalStateException("Cannot allocate order in status: " + order.getStatus());
        }
        if ("ALLOCATED".equals(order.getStatus())) {
            List<OrderAllocation> existing = allocationRepository
                    .findByTenantIdAndWarehouseIdAndOrderNumberAndStatus(tenantId, warehouseId, orderNumber, "RESERVED");
            return AllocationExecutionResult.builder()
                    .orderNumber(orderNumber)
                    .orderStatus(order.getStatus())
                    .strategyUsed(order.getAllocationStrategyOverride() != null ? order.getAllocationStrategyOverride() : "FEFO")
                    .appliedRuleName("ALREADY_ALLOCATED")
                    .totalRequestedQty(order.getLines().stream().mapToDouble(SalesOrderLine::getOrderedQty).sum())
                    .totalAllocatedQty(order.getLines().stream().mapToDouble(l -> l.getAllocatedQty() != null ? l.getAllocatedQty() : 0.0).sum())
                    .totalBackorderedQty(0.0)
                    .allocations(existing)
                    .shortageMessages(List.of())
                    .build();
        }

        String explicitStrategy = (effectiveReq.getStrategyOverride() != null && !effectiveReq.getStrategyOverride().isBlank())
                ? effectiveReq.getStrategyOverride()
                : order.getAllocationStrategyOverride();

        String firstSku = order.getLines().getFirst().getSkuCode();
        RuleStrategyResult ruleResult = integrationClient.resolveAllocationStrategy(
                tenantId, warehouseId, firstSku, order.getPriority(), explicitStrategy);

        // Step 1: Pre-plan candidate slices per line so we can enforce allowPartialShipment before touching inventory
        Map<Integer, List<StockCandidate>> plannedCandidatesByLine = new HashMap<>();
        List<String> shortageMessages = new ArrayList<>();
        boolean fullFillPossible = true;

        for (SalesOrderLine line : order.getLines()) {
            if ("CANCELLED".equals(line.getLineStatus()) || line.getUnallocatedQty() <= 0.001) {
                continue;
            }

            List<StockCandidate> filtered = filterEligibleCandidates(
                    integrationClient.findAvailableCandidates(tenantId, warehouseId, line.getSkuCode(), ruleResult.getStrategy()),
                    line,
                    effectiveReq.getPreferredZonePrefix()
            );

            double totalEligibleAvailable = filtered.stream().mapToDouble(StockCandidate::getAvailableQty).sum();
            if (totalEligibleAvailable + 0.001 < line.getUnallocatedQty()) {
                fullFillPossible = false;
                shortageMessages.add(String.format(
                        "Line %d (SKU %s): needed %.2f, eligible available %.2f",
                        line.getLineNumber(), line.getSkuCode(), line.getUnallocatedQty(), totalEligibleAvailable
                ));
            }
            plannedCandidatesByLine.put(line.getLineNumber(), filtered);
        }

        // Enforce all-or-nothing rule if customer set allowPartialShipment = false
        if (!order.isAllowPartialShipment() && !fullFillPossible) {
            for (SalesOrderLine line : order.getLines()) {
                if (!"CANCELLED".equals(line.getLineStatus()) && line.getUnallocatedQty() > 0.001) {
                    double backorder = order.isAllowBackorder() ? line.getUnallocatedQty() : 0.0;
                    salesOrderService.applyLineAllocation(orderNumber, line.getLineNumber(), 0.0, backorder);
                }
            }
            SalesOrder updatedOrder = salesOrderService.getByOrderNumber(orderNumber);
            emitAllocationEvent(tenantId, warehouseId, updatedOrder, "ORDER_BACKORDERED", 0.0);

            return AllocationExecutionResult.builder()
                    .orderNumber(orderNumber)
                    .orderStatus(updatedOrder.getStatus())
                    .strategyUsed(ruleResult.getStrategy())
                    .appliedRuleName(ruleResult.getMatchedRuleName())
                    .totalRequestedQty(updatedOrder.getLines().stream().mapToDouble(SalesOrderLine::getOrderedQty).sum())
                    .totalAllocatedQty(0.0)
                    .totalBackorderedQty(updatedOrder.getLines().stream().mapToDouble(l -> l.getBackorderedQty() != null ? l.getBackorderedQty() : 0.0).sum())
                    .allocations(List.of())
                    .shortageMessages(shortageMessages)
                    .build();
        }

        // Step 2: Execute remote reservations in wms-inventory-service with Saga compensating rollback on failure
        List<OrderAllocation> newlyCreatedAllocations = new ArrayList<>();
        try {
            for (SalesOrderLine line : order.getLines()) {
                double neededForLine = line.getUnallocatedQty();
                if ("CANCELLED".equals(line.getLineStatus()) || neededForLine <= 0.001) {
                    continue;
                }

                List<StockCandidate> candidates = plannedCandidatesByLine.getOrDefault(line.getLineNumber(), List.of());
                double remainingToAllocate = neededForLine;
                double lineAllocatedNow = 0.0;

                for (StockCandidate candidate : candidates) {
                    if (remainingToAllocate <= 0.001) {
                        break;
                    }
                    double reserveQty = Math.min(remainingToAllocate, candidate.getAvailableQty());

                    integrationClient.reserveInventory(
                            tenantId, warehouseId, orderNumber,
                            candidate.getLocationCode(), candidate.getLpn(),
                            line.getSkuCode(), candidate.getLotNumber(),
                            reserveQty, effectiveReq.getOperatorId()
                    );

                    OrderAllocation alloc = new OrderAllocation();
                    alloc.setTenantId(tenantId);
                    alloc.setWarehouseId(warehouseId);
                    alloc.setAllocationNumber("ALC-" + UUID.randomUUID().toString().substring(0, 8).toUpperCase());
                    alloc.setOrderNumber(orderNumber);
                    alloc.setLineNumber(line.getLineNumber());
                    alloc.setCustomerCode(order.getCustomerCode());
                    alloc.setOwnerCustomerCode(order.getOwnerCustomerCode());
                    alloc.setSkuCode(line.getSkuCode());
                    alloc.setUom(line.getUom());
                    alloc.setLocationCode(candidate.getLocationCode());
                    alloc.setLpn(candidate.getLpn());
                    alloc.setLotNumber(candidate.getLotNumber());
                    alloc.setExpiryDate(candidate.getExpiryDate());
                    alloc.setAllocatedQty(reserveQty);
                    alloc.setPickedQty(0.0);
                    alloc.setAllocationStrategy(ruleResult.getStrategy());
                    alloc.setAppliedRuleName(ruleResult.getMatchedRuleName());
                    alloc.setStatus("RESERVED");
                    alloc.setAllocatedAt(Instant.now());

                    OrderAllocation savedAlloc = allocationRepository.save(alloc);
                    newlyCreatedAllocations.add(savedAlloc);

                    lineAllocatedNow += reserveQty;
                    remainingToAllocate -= reserveQty;
                }

                double unfulfilled = Math.max(0.0, neededForLine - lineAllocatedNow);
                double backorderQty = (unfulfilled > 0.001 && order.isAllowBackorder()) ? unfulfilled : 0.0;
                salesOrderService.applyLineAllocation(orderNumber, line.getLineNumber(), lineAllocatedNow, backorderQty);
            }
        } catch (Exception ex) {
            log.error("Allocation failed mid-execution for order={}, rolling back {} reservation(s): {}",
                    orderNumber, newlyCreatedAllocations.size(), ex.getMessage());
            for (OrderAllocation reserved : newlyCreatedAllocations) {
                try {
                    integrationClient.releaseInventoryReservation(
                            tenantId, warehouseId, orderNumber,
                            reserved.getLocationCode(), reserved.getLpn(),
                            reserved.getSkuCode(), reserved.getLotNumber(),
                            reserved.getAllocatedQty(), "ALLOCATION_SAGA_COMPENSATION"
                    );
                } catch (Exception rollbackEx) {
                    log.error("Failed compensating release for allocation {}: {}",
                            reserved.getAllocationNumber(), rollbackEx.getMessage());
                }
            }
            throw new IllegalStateException("Order allocation failed and was rolled back: " + ex.getMessage(), ex);
        }

        SalesOrder updatedOrder = salesOrderService.getByOrderNumber(orderNumber);
        double totalReq = updatedOrder.getLines().stream().mapToDouble(SalesOrderLine::getOrderedQty).sum();
        double totalAlloc = updatedOrder.getLines().stream()
                .mapToDouble(l -> l.getAllocatedQty() != null ? l.getAllocatedQty() : 0.0).sum();
        double totalBack = updatedOrder.getLines().stream()
                .mapToDouble(l -> l.getBackorderedQty() != null ? l.getBackorderedQty() : 0.0).sum();

        String eventType = switch (updatedOrder.getStatus()) {
            case "ALLOCATED" -> "ORDER_ALLOCATED";
            case "PARTIALLY_ALLOCATED" -> "ORDER_PARTIALLY_ALLOCATED";
            default -> "ORDER_BACKORDERED";
        };
        emitAllocationEvent(tenantId, warehouseId, updatedOrder, eventType, totalAlloc);

        return AllocationExecutionResult.builder()
                .orderNumber(orderNumber)
                .orderStatus(updatedOrder.getStatus())
                .strategyUsed(ruleResult.getStrategy())
                .appliedRuleName(ruleResult.getMatchedRuleName())
                .totalRequestedQty(totalReq)
                .totalAllocatedQty(totalAlloc)
                .totalBackorderedQty(totalBack)
                .allocations(newlyCreatedAllocations)
                .shortageMessages(shortageMessages)
                .build();
    }

    /**
     * Runs priority-ranked batch allocation across all eligible orders for the current tenant & warehouse.
     */
    public List<AllocationExecutionResult> allocateAllEligibleOrders(AllocateOrderRequest req) {
        List<SalesOrder> eligible = salesOrderService.findAllocationEligibleOrders().stream()
                .sorted(Comparator
                        .comparingInt((SalesOrder o) -> priorityRank(o.getPriority()))
                        .thenComparing(o -> o.getSlaCutoffAt() != null ? o.getSlaCutoffAt() : Instant.MAX))
                .toList();

        List<AllocationExecutionResult> results = new ArrayList<>();
        for (SalesOrder order : eligible) {
            results.add(allocateOrder(order.getOrderNumber(), req));
        }
        return results;
    }

    /**
     * Releases all RESERVED allocations for an order back to AVAILABLE inventory.
     */
    @Transactional
    public SalesOrder deallocateOrder(String orderNumber, String operatorId) {
        String tenantId = TenantContext.getTenantId();
        String warehouseId = requireWarehouseId();

        SalesOrder order = salesOrderService.getByOrderNumber(orderNumber);
        if ("SHIPPED".equals(order.getStatus()) || "PICKING".equals(order.getStatus())) {
            throw new IllegalStateException("Cannot deallocate order in status: " + order.getStatus());
        }

        List<OrderAllocation> activeAllocations = allocationRepository
                .findByTenantIdAndWarehouseIdAndOrderNumberAndStatus(tenantId, warehouseId, orderNumber, "RESERVED");

        for (OrderAllocation alloc : activeAllocations) {
            integrationClient.releaseInventoryReservation(
                    tenantId, warehouseId, orderNumber,
                    alloc.getLocationCode(), alloc.getLpn(),
                    alloc.getSkuCode(), alloc.getLotNumber(),
                    alloc.getAllocatedQty(), operatorId
            );
            alloc.setStatus("CANCELLED");
            alloc.setReleasedAt(Instant.now());
            allocationRepository.save(alloc);
        }

        for (SalesOrderLine line : order.getLines()) {
            double currentAlloc = line.getAllocatedQty() != null ? line.getAllocatedQty() : 0.0;
            if (currentAlloc > 0.0) {
                salesOrderService.applyLineAllocation(orderNumber, line.getLineNumber(), -currentAlloc, 0.0);
            }
        }

        SalesOrder refreshed = salesOrderService.releaseForAllocation(orderNumber);
        emitAllocationEvent(tenantId, warehouseId, refreshed, "ORDER_DEALLOCATED", 0.0);
        return refreshed;
    }

    public List<OrderAllocation> listAllocations(String orderNumber, String status) {
        String tenantId = TenantContext.getTenantId();
        String warehouseId = requireWarehouseId();
        if (orderNumber != null && !orderNumber.isBlank() && status != null && !status.isBlank()) {
            return allocationRepository.findByTenantIdAndWarehouseIdAndOrderNumberAndStatus(
                    tenantId, warehouseId, orderNumber, status.toUpperCase());
        }
        if (orderNumber != null && !orderNumber.isBlank()) {
            return allocationRepository.findByTenantIdAndWarehouseIdAndOrderNumber(tenantId, warehouseId, orderNumber);
        }
        if (status != null && !status.isBlank()) {
            return allocationRepository.findByTenantIdAndWarehouseIdAndStatus(tenantId, warehouseId, status.toUpperCase());
        }
        return allocationRepository.findByTenantIdAndWarehouseId(tenantId, warehouseId);
    }

    private List<StockCandidate> filterEligibleCandidates(
            List<StockCandidate> rawCandidates, SalesOrderLine line, String preferredZonePrefix) {

        LocalDate minExpiryCutoff = (line.getMinRemainingShelfLifeDays() != null && line.getMinRemainingShelfLifeDays() > 0)
                ? LocalDate.now().plusDays(line.getMinRemainingShelfLifeDays())
                : null;

        List<StockCandidate> filtered = rawCandidates.stream()
                .filter(c -> {
                    // Enforce customer-pinned dye-lot / batch if requested on order line
                    if (line.getRequestedLotNumber() != null && !line.getRequestedLotNumber().isBlank()) {
                        return line.getRequestedLotNumber().equalsIgnoreCase(c.getLotNumber());
                    }
                    return true;
                })
                .filter(c -> {
                    // Enforce minimum remaining shelf life for pharma/food customers
                    if (minExpiryCutoff != null && c.getExpiryDate() != null) {
                        return !c.getExpiryDate().isBefore(minExpiryCutoff);
                    }
                    return true;
                })
                .toList();

        if (preferredZonePrefix != null && !preferredZonePrefix.isBlank()) {
            String prefix = preferredZonePrefix.trim().toUpperCase();
            return filtered.stream()
                    .sorted(Comparator.comparingInt(c -> c.getLocationCode().toUpperCase().startsWith(prefix) ? 0 : 1))
                    .toList();
        }
        return filtered;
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

    private void emitAllocationEvent(
            String tenantId, String warehouseId, SalesOrder order, String eventType, double totalAllocatedQty) {

        outboxPublisher.recordEvent(
                tenantId,
                "SalesOrder",
                order.getId(),
                eventType,
                OUTBOUND_ORDERS_TOPIC,
                Map.ofEntries(
                        Map.entry("tenantId", tenantId),
                        Map.entry("warehouseId", warehouseId),
                        Map.entry("orderNumber", order.getOrderNumber()),
                        Map.entry("customerCode", order.getCustomerCode()),
                        Map.entry("priority", order.getPriority()),
                        Map.entry("orderStatus", order.getStatus()),
                        Map.entry("totalAllocatedQty", totalAllocatedQty)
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