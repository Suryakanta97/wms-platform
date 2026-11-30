package com.wms.putaway.directed.messaging;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.wms.common.idempotency.IdempotencyService;
import com.wms.common.tenant.TenantContext;
import com.wms.putaway.directed.dto.CreatePutawayTaskRequest;
import com.wms.putaway.directed.service.DirectedPutawayService;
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
public class InboundPutawayEventConsumer {

    private final DirectedPutawayService putawayService;
    private final IdempotencyService idempotencyService;
    private final ObjectMapper objectMapper;

    @KafkaListener(topics = "wms.inbound.events", groupId = "wms-putaway-service-group")
    public void onInboundEvent(
            @Payload String rawPayload,
            @Header(name = "eventId", required = false) String headerEventId,
            @Header(name = "tenantId", required = false) String headerTenantId,
            @Header(name = "eventType", required = false) String headerEventType) {
        try {
            Map<String, Object> payload = objectMapper.readValue(rawPayload, new TypeReference<>() {});
            String eventType = headerEventType != null
                    ? headerEventType
                    : String.valueOf(payload.getOrDefault("eventType", ""));

            if (!"PUTAWAY_ELIGIBLE".equalsIgnoreCase(eventType)) {
                return;
            }

            String tenantId = headerTenantId != null
                    ? headerTenantId
                    : String.valueOf(payload.get("tenantId"));
            String warehouseId = String.valueOf(payload.get("warehouseId"));
            String eventId = headerEventId != null
                    ? headerEventId
                    : "putaway:" + payload.get("lpn") + ":" + rawPayload.hashCode();

            if (!idempotencyService.tryAcquireEvent(tenantId, eventId)) {
                log.info("Skipping duplicate PUTAWAY_ELIGIBLE event tenant={} eventId={}", tenantId, eventId);
                return;
            }

            TenantContext.setTenantId(tenantId);
            TenantContext.setWarehouseId(warehouseId);

            String lpn = String.valueOf(payload.get("lpn"));
            String skuCode = String.valueOf(payload.get("skuCode"));
            String uom = String.valueOf(payload.getOrDefault("uom", "EACH"));
            double qty = Double.parseDouble(String.valueOf(payload.getOrDefault("goodQty", "1.0")));
            String stagingLoc = String.valueOf(payload.getOrDefault("stagingLocationCode", "STAGE-IN-01"));
            String lotNumber = payload.get("lotNumber") != null && !"null".equals(String.valueOf(payload.get("lotNumber")))
                    ? String.valueOf(payload.get("lotNumber"))
                    : null;

            String sourceDocNo = payload.get("grnNumber") != null && !"null".equals(String.valueOf(payload.get("grnNumber")))
                    ? String.valueOf(payload.get("grnNumber"))
                    : String.valueOf(payload.getOrDefault("sourceDocument", ""));

            CreatePutawayTaskRequest taskReq = CreatePutawayTaskRequest.builder()
                    .putawayType(payload.containsKey("inspectionNumber") ? "QC_RELEASE" : "INBOUND_RECEIPT")
                    .sourceDocumentType(payload.containsKey("inspectionNumber") ? "QC_INSPECTION" : "GRN")
                    .sourceDocumentNumber(sourceDocNo)
                    .lpn(lpn)
                    .skuCode(skuCode)
                    .uom(uom)
                    .quantity(qty)
                    .lotNumber(lotNumber)
                    .sourceLocationCode(stagingLoc)
                    .priority("NORMAL")
                    .build();

            putawayService.createDirectedTask(taskReq);
            log.info("Auto-created directed putaway task for tenant={} lpn={} sku={}", tenantId, lpn, skuCode);

        } catch (Exception ex) {
            log.error("Failed processing PUTAWAY_ELIGIBLE event: {}", ex.getMessage(), ex);
            throw new IllegalStateException("Putaway event processing failed", ex);
        } finally {
            TenantContext.clear();
        }
    }
}