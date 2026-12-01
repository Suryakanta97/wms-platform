package com.wms.order.sales.messaging;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.wms.common.idempotency.IdempotencyService;
import com.wms.common.tenant.TenantContext;
import com.wms.order.allocation.model.OrderAllocation;
import com.wms.order.allocation.repository.OrderAllocationRepository;
import com.wms.order.sales.service.SalesOrderService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.messaging.handler.annotation.Header;
import org.springframework.messaging.handler.annotation.Payload;
import org.springframework.stereotype.Component;

import java.util.List;
import java.util.Map;

@Slf4j
@Component
@RequiredArgsConstructor
public class ShipmentDispatchOrderConsumer {

    private final SalesOrderService salesOrderService;
    private final OrderAllocationRepository allocationRepository;
    private final IdempotencyService idempotencyService;
    private final ObjectMapper objectMapper;

    @KafkaListener(topics = "wms.outbound.shipping", groupId = "wms-order-dispatch-group")
    public void onShipmentDispatched(
            @Payload String rawPayload,
            @Header(name = "eventId", required = false) String headerEventId,
            @Header(name = "tenantId", required = false) String headerTenantId,
            @Header(name = "eventType", required = false) String headerEventType) {
        try {
            Map<String, Object> payload = objectMapper.readValue(rawPayload, new TypeReference<>() {});
            String eventType = headerEventType != null
                    ? headerEventType
                    : String.valueOf(payload.getOrDefault("eventType", ""));

            if (!"SHIPMENT_DISPATCHED".equalsIgnoreCase(eventType)) {
                return;
            }

            String tenantId = headerTenantId != null
                    ? headerTenantId
                    : String.valueOf(payload.get("tenantId"));
            String warehouseId = String.valueOf(payload.get("warehouseId"));
            String shipmentNumber = String.valueOf(payload.get("shipmentNumber"));
            String loadNumber = String.valueOf(payload.get("loadNumber"));
            String eventId = headerEventId != null
                    ? headerEventId
                    : "order:dispatch:" + shipmentNumber;

            if (!idempotencyService.tryAcquireEvent(tenantId, eventId)) {
                return;
            }

            TenantContext.setTenantId(tenantId);
            TenantContext.setWarehouseId(warehouseId);

            if (payload.get("orderNumbers") instanceof List<?> orders) {
                for (Object ordObj : orders) {
                    String orderNumber = String.valueOf(ordObj);
                    salesOrderService.markOrderShipped(orderNumber, shipmentNumber, loadNumber);

                    List<OrderAllocation> allocs = allocationRepository
                            .findByTenantIdAndWarehouseIdAndOrderNumber(tenantId, warehouseId, orderNumber);
                    for (OrderAllocation alloc : allocs) {
                        if (!"CANCELLED".equals(alloc.getStatus())) {
                            alloc.setPickedQty(alloc.getAllocatedQty());
                            alloc.setStatus("SHIPPED");
                            allocationRepository.save(alloc);
                        }
                    }
                }
            }
            log.info("Synchronized SHIPMENT_DISPATCHED onto SalesOrders for tenant={} shipment={}",
                    tenantId, shipmentNumber);

        } catch (Exception ex) {
            log.error("Failed updating SalesOrders on SHIPMENT_DISPATCHED: {}", ex.getMessage(), ex);
            throw new IllegalStateException("Order dispatch synchronization failed", ex);
        } finally {
            TenantContext.clear();
        }
    }
}