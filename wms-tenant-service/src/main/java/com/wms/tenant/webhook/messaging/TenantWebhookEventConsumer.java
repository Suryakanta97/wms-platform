package com.wms.tenant.webhook.messaging;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.wms.common.idempotency.IdempotencyService;
import com.wms.common.tenant.TenantContext;
import com.wms.tenant.webhook.service.TenantWebhookService;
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
public class TenantWebhookEventConsumer {

    private final TenantWebhookService webhookService;
    private final IdempotencyService idempotencyService;
    private final ObjectMapper objectMapper;

    @SuppressWarnings("unchecked")
    @KafkaListener(
            topics = {
                    "wms.inbound.events",
                    "wms.inventory.movements",
                    "wms.outbound.orders",
                    "wms.outbound.picking",
                    "wms.outbound.shipping",
                    "wms.analytics.billing",
                    "wms.tenant.events"
            },
            groupId = "wms-tenant-webhook-dispatcher-group"
    )
    public void onDomainEvent(
            @Payload String rawPayload,
            @Header(name = "eventId", required = false) String headerEventId,
            @Header(name = "tenantId", required = false) String headerTenantId,
            @Header(name = "eventType", required = false) String headerEventType) {
        try {
            Map<String, Object> payload = objectMapper.readValue(rawPayload, Map.class);
            String eventType = headerEventType != null
                    ? headerEventType
                    : String.valueOf(payload.getOrDefault("eventType", ""));

            if (eventType.isBlank() || "TENANT_WEBHOOK_SUBSCRIBED".equalsIgnoreCase(eventType)) {
                return;
            }

            String tenantId = headerTenantId != null
                    ? headerTenantId
                    : (payload.get("tenantId") != null ? String.valueOf(payload.get("tenantId")) : null);

            if (tenantId == null || tenantId.isBlank() || "null".equalsIgnoreCase(tenantId)) {
                return;
            }

            String warehouseId = payload.get("warehouseId") != null
                    ? String.valueOf(payload.get("warehouseId"))
                    : "ALL";

            String eventId = headerEventId != null
                    ? "whk:" + headerEventId
                    : "whk:" + eventType + ":" + rawPayload.hashCode();

            if (!idempotencyService.tryAcquireEvent(tenantId, eventId)) {
                return;
            }

            TenantContext.setTenantId(tenantId);
            TenantContext.setWarehouseId(warehouseId);

            webhookService.dispatchEventToSubscribers(tenantId, warehouseId, eventId, eventType, payload);

        } catch (Exception ex) {
            log.warn("Webhook fan-out skipped: {}", ex.getMessage());
        } finally {
            TenantContext.clear();
        }
    }
}