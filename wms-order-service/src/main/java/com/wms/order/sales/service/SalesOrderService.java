package com.wms.order.sales.service;

import com.wms.common.outbox.OutboxPublisher;
import com.wms.common.tenant.TenantContext;
import com.wms.order.sales.dto.CancelSalesOrderRequest;
import com.wms.order.sales.dto.CreateSalesOrderRequest;
import com.wms.order.sales.dto.UpdateOrderRoutingAndHoldRequest;
import com.wms.order.sales.model.SalesOrder;
import com.wms.order.sales.model.SalesOrderLine;
import com.wms.order.sales.repository.SalesOrderRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

@Service
@RequiredArgsConstructor
public class SalesOrderService {

    private static final String OUTBOUND_ORDERS_TOPIC = "wms.outbound.orders";

    private final SalesOrderRepository orderRepository;
    private final OutboxPublisher outboxPublisher;

    @Transactional
    public SalesOrder createSalesOrder(CreateSalesOrderRequest req) {
        String tenantId = TenantContext.getTenantId();
        String warehouseId = requireWarehouseId();

        orderRepository.findByTenantIdAndWarehouseIdAndOrderNumber(tenantId, warehouseId, req.getOrderNumber())
                .ifPresent(existing -> {
                    throw new IllegalArgumentException("Sales order already exists: " + req.getOrderNumber());
                });

        Set<Integer> seenLineNumbers = new HashSet<>();
        double totalValue = 0.0;
        for (SalesOrderLine line : req.getLines()) {
            if (!seenLineNumbers.add(line.getLineNumber())) {
                throw new IllegalArgumentException("Duplicate lineNumber " + line.getLineNumber() + " on order " + req.getOrderNumber());
            }
            line.setAllocatedQty(0.0);
            line.setPickedQty(0.0);
            line.setPackedQty(0.0);
            line.setShippedQty(0.0);
            line.setBackorderedQty(0.0);
            line.setLineStatus("OPEN");
            if (line.getUnitPrice() != null) {
                totalValue += line.getOrderedQty() * line.getUnitPrice();
            }
        }

        SalesOrder order = new SalesOrder();
        order.setTenantId(tenantId);
        order.setWarehouseId(warehouseId);
        order.setOrderNumber(req.getOrderNumber());
        order.setExternalErpOrderId(req.getExternalErpOrderId());
        order.setOrderType(req.getOrderType() != null ? req.getOrderType().toUpperCase() : "B2B_WHOLESALE");
        order.setCustomerCode(req.getCustomerCode());
        order.setCustomerName(req.getCustomerName());
        order.setOwnerCustomerCode(req.getOwnerCustomerCode());
        order.setPriority(req.getPriority() != null ? req.getPriority().toUpperCase() : "NORMAL");
        order.setRequestedDeliveryAt(req.getRequestedDeliveryAt());
        order.setSlaCutoffAt(req.getSlaCutoffAt());
        order.setCarrierCode(req.getCarrierCode());
        order.setShippingServiceLevel(req.getShippingServiceLevel() != null ? req.getShippingServiceLevel().toUpperCase() : "STANDARD");
        order.setRouteCode(req.getRouteCode());
        order.setIncoterms(req.getIncoterms());
        order.setShippingAddress(req.getShippingAddress());
        order.setAllowPartialShipment(req.isAllowPartialShipment());
        order.setAllowBackorder(req.isAllowBackorder());
        order.setAllocationStrategyOverride(req.getAllocationStrategyOverride());
        order.setCurrency(req.getCurrency() != null ? req.getCurrency() : "INR");
        order.setTotalOrderValue(Math.round(totalValue * 100.0) / 100.0);
        order.setLines(req.getLines());
        order.setCustomAttributes(req.getCustomAttributes());

        if (req.isReleaseImmediately()) {
            order.setStatus("READY_FOR_ALLOCATION");
            order.setReleasedAt(Instant.now());
        } else {
            order.setStatus("CREATED");
        }

        SalesOrder saved = orderRepository.save(order);

        String eventType = req.isReleaseImmediately() ? "SALES_ORDER_RELEASED" : "SALES_ORDER_CREATED";
        outboxPublisher.recordEvent(
                tenantId,
                "SalesOrder",
                saved.getId(),
                eventType,
                OUTBOUND_ORDERS_TOPIC,
                Map.ofEntries(
                        Map.entry("tenantId", tenantId),
                        Map.entry("warehouseId", warehouseId),
                        Map.entry("orderNumber", saved.getOrderNumber()),
                        Map.entry("orderType", saved.getOrderType()),
                        Map.entry("customerCode", saved.getCustomerCode()),
                        Map.entry("priority", saved.getPriority()),
                        Map.entry("carrierCode", String.valueOf(saved.getCarrierCode())),
                        Map.entry("routeCode", String.valueOf(saved.getRouteCode())),
                        Map.entry("status", saved.getStatus()),
                        Map.entry("lineCount", saved.getLines().size())
                )
        );
        return saved;
    }

    @Transactional
    public SalesOrder releaseForAllocation(String orderNumber) {
        String tenantId = TenantContext.getTenantId();
        String warehouseId = requireWarehouseId();

        SalesOrder order = getByOrderNumber(orderNumber);
        if (!"CREATED".equals(order.getStatus()) && !"ON_HOLD".equals(order.getStatus())) {
            throw new IllegalStateException("Cannot release order from status: " + order.getStatus());
        }

        order.setStatus("READY_FOR_ALLOCATION");
        order.setHoldReason(null);
        order.setReleasedAt(Instant.now());
        SalesOrder saved = orderRepository.save(order);

        outboxPublisher.recordEvent(
                tenantId,
                "SalesOrder",
                saved.getId(),
                "SALES_ORDER_RELEASED",
                OUTBOUND_ORDERS_TOPIC,
                Map.ofEntries(
                        Map.entry("tenantId", tenantId),
                        Map.entry("warehouseId", warehouseId),
                        Map.entry("orderNumber", saved.getOrderNumber()),
                        Map.entry("customerCode", saved.getCustomerCode()),
                        Map.entry("priority", saved.getPriority()),
                        Map.entry("status", saved.getStatus())
                )
        );
        return saved;
    }

    @Transactional
    public SalesOrder placeOnHold(String orderNumber, UpdateOrderRoutingAndHoldRequest req) {
        String tenantId = TenantContext.getTenantId();
        String warehouseId = requireWarehouseId();

        SalesOrder order = getByOrderNumber(orderNumber);
        if ("SHIPPED".equals(order.getStatus()) || "CANCELLED".equals(order.getStatus())) {
            throw new IllegalStateException("Cannot place order on hold in status: " + order.getStatus());
        }

        order.setStatus("ON_HOLD");
        order.setHoldReason(req != null && req.getHoldReason() != null ? req.getHoldReason() : "ADMINISTRATIVE_HOLD");
        SalesOrder saved = orderRepository.save(order);

        outboxPublisher.recordEvent(
                tenantId,
                "SalesOrder",
                saved.getId(),
                "SALES_ORDER_HOLD_PLACED",
                OUTBOUND_ORDERS_TOPIC,
                Map.ofEntries(
                        Map.entry("tenantId", tenantId),
                        Map.entry("warehouseId", warehouseId),
                        Map.entry("orderNumber", saved.getOrderNumber()),
                        Map.entry("holdReason", saved.getHoldReason())
                )
        );
        return saved;
    }

    @Transactional
    public SalesOrder updatePriorityAndRouting(String orderNumber, UpdateOrderRoutingAndHoldRequest req) {
        SalesOrder order = getByOrderNumber(orderNumber);
        if ("SHIPPED".equals(order.getStatus()) || "CANCELLED".equals(order.getStatus())) {
            throw new IllegalStateException("Cannot modify routing on closed order: " + order.getStatus());
        }

        if (req.getPriority() != null && !req.getPriority().isBlank()) {
            order.setPriority(req.getPriority().toUpperCase());
        }
        if (req.getSlaCutoffAt() != null) {
            order.setSlaCutoffAt(req.getSlaCutoffAt());
        }
        if (req.getCarrierCode() != null && !req.getCarrierCode().isBlank()) {
            order.setCarrierCode(req.getCarrierCode());
        }
        if (req.getShippingServiceLevel() != null && !req.getShippingServiceLevel().isBlank()) {
            order.setShippingServiceLevel(req.getShippingServiceLevel().toUpperCase());
        }
        if (req.getRouteCode() != null && !req.getRouteCode().isBlank()) {
            order.setRouteCode(req.getRouteCode());
        }

        return orderRepository.save(order);
    }

    @Transactional
    public SalesOrder cancelOrder(String orderNumber, CancelSalesOrderRequest req) {
        String tenantId = TenantContext.getTenantId();
        String warehouseId = requireWarehouseId();

        SalesOrder order = getByOrderNumber(orderNumber);
        if ("SHIPPED".equals(order.getStatus()) || "CANCELLED".equals(order.getStatus())) {
            throw new IllegalStateException("Cannot cancel order in status: " + order.getStatus());
        }

        order.setStatus("CANCELLED");
        order.setCancelReason(req.getReason());
        order.getLines().forEach(line -> line.setLineStatus("CANCELLED"));
        SalesOrder saved = orderRepository.save(order);

        outboxPublisher.recordEvent(
                tenantId,
                "SalesOrder",
                saved.getId(),
                "SALES_ORDER_CANCELLED",
                OUTBOUND_ORDERS_TOPIC,
                Map.ofEntries(
                        Map.entry("tenantId", tenantId),
                        Map.entry("warehouseId", warehouseId),
                        Map.entry("orderNumber", saved.getOrderNumber()),
                        Map.entry("cancelledBy", req.getCancelledBy()),
                        Map.entry("reason", req.getReason())
                )
        );
        return saved;
    }

    /**
     * Hook invoked by Module 13 (Allocation) to update allocated & backordered quantities on order lines.
     */
    @Transactional
    public SalesOrder applyLineAllocation(String orderNumber, int lineNumber, double newlyAllocatedQty, double backorderedQty) {
        SalesOrder order = getByOrderNumber(orderNumber);
        SalesOrderLine line = order.getLines().stream()
                .filter(l -> l.getLineNumber() == lineNumber)
                .findFirst()
                .orElseThrow(() -> new IllegalArgumentException("Line " + lineNumber + " not found on order " + orderNumber));

        double totalAllocated = (line.getAllocatedQty() != null ? line.getAllocatedQty() : 0.0) + newlyAllocatedQty;
        line.setAllocatedQty(totalAllocated);
        line.setBackorderedQty(backorderedQty);

        if (totalAllocated + 0.001 >= line.getOrderedQty()) {
            line.setLineStatus("ALLOCATED");
        } else if (totalAllocated > 0.0) {
            line.setLineStatus("PARTIALLY_ALLOCATED");
        } else if (backorderedQty > 0.0) {
            line.setLineStatus("BACKORDERED");
        }

        boolean allAllocated = order.getLines().stream()
                .allMatch(l -> "ALLOCATED".equals(l.getLineStatus()) || "CANCELLED".equals(l.getLineStatus()));
        boolean anyAllocated = order.getLines().stream()
                .anyMatch(l -> (l.getAllocatedQty() != null && l.getAllocatedQty() > 0.0));

        if (allAllocated) {
            order.setStatus("ALLOCATED");
        } else if (anyAllocated) {
            order.setStatus("PARTIALLY_ALLOCATED");
        } else {
            order.setStatus("BACKORDERED");
        }

        return orderRepository.save(order);
    }

    /**
     * Hook invoked by Module 14 (Wave Management) when orders are grouped into a picking wave.
     */
    @Transactional
    public SalesOrder assignWave(String orderNumber, String waveId, String stagingDockCode) {
        SalesOrder order = getByOrderNumber(orderNumber);
        order.setWaveId(waveId);
        if (stagingDockCode != null && !stagingDockCode.isBlank()) {
            order.setAssignedStagingDockCode(stagingDockCode);
        }
        order.setStatus("WAVED");
        return orderRepository.save(order);
    }

    public SalesOrder getByOrderNumber(String orderNumber) {
        String tenantId = TenantContext.getTenantId();
        String warehouseId = requireWarehouseId();
        return orderRepository.findByTenantIdAndWarehouseIdAndOrderNumber(tenantId, warehouseId, orderNumber)
                .orElseThrow(() -> new IllegalArgumentException("Sales order not found: " + orderNumber));
    }

    public List<SalesOrder> listOrders(String status, String customerCode, String waveId) {
        String tenantId = TenantContext.getTenantId();
        String warehouseId = requireWarehouseId();
        if (status != null && !status.isBlank()) {
            return orderRepository.findByTenantIdAndWarehouseIdAndStatus(tenantId, warehouseId, status.toUpperCase());
        }
        if (customerCode != null && !customerCode.isBlank()) {
            return orderRepository.findByTenantIdAndWarehouseIdAndCustomerCode(tenantId, warehouseId, customerCode);
        }
        if (waveId != null && !waveId.isBlank()) {
            return orderRepository.findByTenantIdAndWarehouseIdAndWaveId(tenantId, warehouseId, waveId);
        }
        return orderRepository.findByTenantIdAndWarehouseId(tenantId, warehouseId);
    }

    public List<SalesOrder> findAllocationEligibleOrders() {
        String tenantId = TenantContext.getTenantId();
        String warehouseId = requireWarehouseId();
        return orderRepository.findByTenantIdAndWarehouseIdAndStatusInOrderBySlaCutoffAtAscCreatedAtAsc(
                tenantId, warehouseId, List.of("READY_FOR_ALLOCATION", "PARTIALLY_ALLOCATED", "BACKORDERED"));
    }

    private String requireWarehouseId() {
        String wh = TenantContext.getWarehouseId();
        if (wh == null || wh.isBlank()) {
            throw new IllegalArgumentException("X-Warehouse-Id header is required");
        }
        return wh;
    }

    @Transactional
    public SalesOrder clearWave(String orderNumber) {
        SalesOrder order = getByOrderNumber(orderNumber);
        order.setWaveId(null);
        order.setAssignedStagingDockCode(null);

        boolean allAllocated = order.getLines().stream()
                .allMatch(l -> "ALLOCATED".equals(l.getLineStatus()) || "CANCELLED".equals(l.getLineStatus()));
        order.setStatus(allAllocated ? "ALLOCATED" : "PARTIALLY_ALLOCATED");
        return orderRepository.save(order);
    }

    @Transactional
    public SalesOrder markOrderShipped(String orderNumber, String shipmentNumber, String loadNumber) {
        SalesOrder order = getByOrderNumber(orderNumber);
        if ("SHIPPED".equals(order.getStatus())) {
            return order;
        }
        order.setShipmentNumber(shipmentNumber);
        order.setLoadId(loadNumber);
        order.setShippedAt(Instant.now());
        order.setStatus("SHIPPED");

        for (SalesOrderLine line : order.getLines()) {
            if (!"CANCELLED".equals(line.getLineStatus())) {
                double alloc = line.getAllocatedQty() != null ? line.getAllocatedQty() : 0.0;
                line.setPickedQty(alloc);
                line.setPackedQty(alloc);
                line.setShippedQty(alloc);
                line.setLineStatus("SHIPPED");
            }
        }
        return orderRepository.save(order);
    }
}