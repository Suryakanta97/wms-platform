package com.wms.analytics.kpi.messaging;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.wms.analytics.kpi.service.WarehouseAnalyticsService;
import com.wms.common.idempotency.IdempotencyService;
import com.wms.common.tenant.TenantContext;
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
public class AnalyticsDomainEventConsumer {

    private final WarehouseAnalyticsService analyticsService;
    private final IdempotencyService idempotencyService;
    private final ObjectMapper objectMapper;

    @KafkaListener(
            topics = {
                    "wms.inbound.events",
                    "wms.inventory.movements",
                    "wms.outbound.orders",
                    "wms.outbound.picking",
                    "wms.outbound.shipping"
            },
            groupId = "wms-analytics-service-group"
    )
    public void onWmsDomainEvent(
            @Payload String rawPayload,
            @Header(name = "eventId", required = false) String headerEventId,
            @Header(name = "tenantId", required = false) String headerTenantId,
            @Header(name = "eventType", required = false) String headerEventType) {
        try {
            Map<String, Object> payload = objectMapper.readValue(rawPayload, new TypeReference<>() {});
            String eventType = headerEventType != null
                    ? headerEventType
                    : (payload.get("eventType") != null ? String.valueOf(payload.get("eventType")) : "");

            if (eventType.isBlank()) {
                return;
            }

            String tenantId = headerTenantId != null
                    ? headerTenantId
                    : (payload.get("tenantId") != null ? String.valueOf(payload.get("tenantId")) : null);
            String warehouseId = payload.get("warehouseId") != null ? String.valueOf(payload.get("warehouseId")) : null;

            if (tenantId == null || tenantId.isBlank() || "null".equalsIgnoreCase(tenantId)
                    || warehouseId == null || warehouseId.isBlank() || "null".equalsIgnoreCase(warehouseId)) {
                return;
            }

            String eventId = headerEventId != null
                    ? headerEventId
                    : "analytics:" + eventType + ":" + rawPayload.hashCode();

            if (!idempotencyService.tryAcquireEvent(tenantId, eventId)) {
                return;
            }

            TenantContext.setTenantId(tenantId);
            TenantContext.setWarehouseId(warehouseId);

            analyticsService.projectDomainEvent(tenantId, warehouseId, eventType, payload);

        } catch (Exception ex) {
            log.error("Failed projecting event into analytics read model: {}", ex.getMessage(), ex);
            throw new IllegalStateException("Analytics event projection failed", ex);
        } finally {
            TenantContext.clear();
        }
    }
}