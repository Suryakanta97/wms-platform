package com.wms.analytics.ai.messaging;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.wms.analytics.ai.service.AiPredictiveIntelligenceService;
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
public class AiDemandSignalConsumer {

    private final AiPredictiveIntelligenceService aiService;
    private final IdempotencyService idempotencyService;
    private final ObjectMapper objectMapper;

    @SuppressWarnings("unchecked")
    @KafkaListener(
            topics = {"wms.outbound.orders", "wms.outbound.picking"},
            groupId = "wms-analytics-ai-demand-group"
    )
    public void onDemandSignal(
            @Payload String rawPayload,
            @Header(name = "eventId", required = false) String headerEventId,
            @Header(name = "tenantId", required = false) String headerTenantId,
            @Header(name = "eventType", required = false) String headerEventType) {
        try {
            Map<String, Object> payload = objectMapper.readValue(rawPayload, Map.class);
            String eventType = headerEventType != null
                    ? headerEventType
                    : String.valueOf(payload.getOrDefault("eventType", ""));

            if (!"PICK_TASK_COMPLETED".equalsIgnoreCase(eventType)
                    && !"SHORT_PICK_DETECTED".equalsIgnoreCase(eventType)
                    && !"ORDER_BACKORDERED".equalsIgnoreCase(eventType)) {
                return;
            }

            String skuCode = payload.get("skuCode") != null ? String.valueOf(payload.get("skuCode")) : "";
            if (skuCode.isBlank() || "null".equalsIgnoreCase(skuCode)) {
                return;
            }

            String tenantId = headerTenantId != null
                    ? headerTenantId
                    : String.valueOf(payload.get("tenantId"));
            String warehouseId = String.valueOf(payload.get("warehouseId"));
            String eventId = headerEventId != null
                    ? "ai-demand:" + headerEventId
                    : "ai-demand:" + eventType + ":" + rawPayload.hashCode();

            if (!idempotencyService.tryAcquireEvent(tenantId, eventId)) {
                return;
            }

            TenantContext.setTenantId(tenantId);
            TenantContext.setWarehouseId(warehouseId);

            if ("PICK_TASK_COMPLETED".equalsIgnoreCase(eventType)) {
                double picked = parseDouble(payload.get("totalPickedQty"));
                aiService.recordLiveDemandSignal(tenantId, warehouseId, skuCode, picked, picked, 0.0, 0L);
            } else if ("SHORT_PICK_DETECTED".equalsIgnoreCase(eventType)) {
                double shortQty = parseDouble(payload.get("shortPickedQty"));
                aiService.recordLiveDemandSignal(tenantId, warehouseId, skuCode, shortQty, 0.0, shortQty, 1L);
            } else if ("ORDER_BACKORDERED".equalsIgnoreCase(eventType)) {
                double backorderQty = Math.max(1.0, parseDouble(payload.get("backorderedQty")));
                aiService.recordLiveDemandSignal(tenantId, warehouseId, skuCode, backorderQty, 0.0, backorderQty, 0L);
            }
        } catch (Exception ex) {
            log.warn("AI demand signal ingestion skipped: {}", ex.getMessage());
        } finally {
            TenantContext.clear();
        }
    }

    private double parseDouble(Object val) {
        if (val == null || "null".equalsIgnoreCase(String.valueOf(val))) {
            return 0.0;
        }
        try {
            return Double.parseDouble(String.valueOf(val));
        } catch (NumberFormatException ex) {
            return 0.0;
        }
    }
}