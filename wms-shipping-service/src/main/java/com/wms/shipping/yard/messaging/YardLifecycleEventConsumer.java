package com.wms.shipping.yard.messaging;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.wms.common.idempotency.IdempotencyService;
import com.wms.common.tenant.TenantContext;
import com.wms.shipping.yard.service.YardManagementService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.messaging.handler.annotation.Header;
import org.springframework.messaging.handler.annotation.Payload;
import org.springframework.stereotype.Component;

import java.util.Map;

@Slf4j
@Component
@RequiredArgsConstructor
public class YardLifecycleEventConsumer {

    private final YardManagementService yardService;
    private final IdempotencyService idempotencyService;
    private final ObjectMapper objectMapper;

    @SuppressWarnings("unchecked")
    @KafkaListener(
            topics = {"wms.outbound.shipping", "wms.inbound.events"},
            groupId = "wms-shipping-yard-group"
    )
    public void onYardLifecycleEvent(
            @Payload String rawPayload,
            @Header(name = "eventId", required = false) String headerEventId,
            @Header(name = "tenantId", required = false) String headerTenantId,
            @Header(name = "eventType", required = false) String headerEventType) {
        try {
            Map<String, Object> payload = objectMapper.readValue(rawPayload, Map.class);
            String eventType = headerEventType != null
                    ? headerEventType
                    : String.valueOf(payload.getOrDefault("eventType", ""));

            if (!"SHIPMENT_DISPATCHED".equalsIgnoreCase(eventType)
                    && !"GRN_COMPLETED".equalsIgnoreCase(eventType)) {
                return;
            }

            String tenantId = headerTenantId != null
                    ? headerTenantId
                    : String.valueOf(payload.get("tenantId"));
            String warehouseId = String.valueOf(payload.get("warehouseId"));
            String eventId = headerEventId != null
                    ? "yard:" + headerEventId
                    : "yard:" + eventType + ":" + rawPayload.hashCode();

            if (!idempotencyService.tryAcquireEvent(tenantId, eventId)) {
                return;
            }

            TenantContext.setTenantId(tenantId);
            TenantContext.setWarehouseId(warehouseId);

            if ("SHIPMENT_DISPATCHED".equalsIgnoreCase(eventType)) {
                String loadNo = payload.get("loadNumber") != null ? String.valueOf(payload.get("loadNumber")) : null;
                String shpNo = payload.get("shipmentNumber") != null ? String.valueOf(payload.get("shipmentNumber")) : null;
                String sealNo = payload.get("trailerSealNumber") != null ? String.valueOf(payload.get("trailerSealNumber")) : null;
                if (loadNo != null) {
                    yardService.onOutboundShipmentDispatched(loadNo, shpNo, sealNo);
                }
            } else if ("GRN_COMPLETED".equalsIgnoreCase(eventType)) {
                String asnNo = payload.get("asnNumber") != null ? String.valueOf(payload.get("asnNumber")) : null;
                if (asnNo != null && !"null".equalsIgnoreCase(asnNo)) {
                    yardService.onInboundGrnCompleted(asnNo);
                }
            }
        } catch (Exception ex) {
            log.warn("Yard lifecycle event processing skipped: {}", ex.getMessage());
        } finally {
            TenantContext.clear();
        }
    }
}