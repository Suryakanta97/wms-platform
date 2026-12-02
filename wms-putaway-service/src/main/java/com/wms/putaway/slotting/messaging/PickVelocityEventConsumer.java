package com.wms.putaway.slotting.messaging;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.wms.common.idempotency.IdempotencyService;
import com.wms.common.tenant.TenantContext;
import com.wms.putaway.slotting.dto.RecordPickVelocityRequest;
import com.wms.putaway.slotting.service.SlottingOptimizationService;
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
public class PickVelocityEventConsumer {

    private final SlottingOptimizationService slottingService;
    private final IdempotencyService idempotencyService;
    private final ObjectMapper objectMapper;

    @SuppressWarnings("unchecked")
    @KafkaListener(topics = "wms.outbound.picking", groupId = "wms-putaway-slotting-group")
    public void onPickCompleted(
            @Payload String rawPayload,
            @Header(name = "eventId", required = false) String headerEventId,
            @Header(name = "tenantId", required = false) String headerTenantId,
            @Header(name = "eventType", required = false) String headerEventType) {
        try {
            Map<String, Object> payload = objectMapper.readValue(rawPayload, Map.class);
            String eventType = headerEventType != null
                    ? headerEventType
                    : String.valueOf(payload.getOrDefault("eventType", ""));

            if (!"PICK_TASK_COMPLETED".equalsIgnoreCase(eventType)) {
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
            String taskNo = String.valueOf(payload.getOrDefault("pickTaskNumber", rawPayload.hashCode()));
            String eventId = headerEventId != null
                    ? "slotting:" + headerEventId
                    : "slotting:pick:" + taskNo;

            if (!idempotencyService.tryAcquireEvent(tenantId, eventId)) {
                return;
            }

            TenantContext.setTenantId(tenantId);
            TenantContext.setWarehouseId(warehouseId);

            double qty = payload.get("totalPickedQty") != null
                    ? Double.parseDouble(String.valueOf(payload.get("totalPickedQty")))
                    : 1.0;

            RecordPickVelocityRequest velReq = new RecordPickVelocityRequest();
            velReq.setSkuCode(skuCode);
            velReq.setPickHits(1L);
            velReq.setUnitsPicked(Math.max(1.0, qty));
            slottingService.recordPickActivity(velReq);

        } catch (Exception ex) {
            log.warn("Pick velocity update skipped: {}", ex.getMessage());
        } finally {
            TenantContext.clear();
        }
    }
}