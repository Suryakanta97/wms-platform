package com.wms.picking.packing.messaging;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.wms.common.idempotency.IdempotencyService;
import com.wms.common.tenant.TenantContext;
import com.wms.picking.packing.dto.OpenPackSessionRequest;
import com.wms.picking.packing.service.PackingExecutionService;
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
public class PackReadyEventConsumer {

    private final PackingExecutionService packingService;
    private final IdempotencyService idempotencyService;
    private final ObjectMapper objectMapper;

    @KafkaListener(topics = "wms.outbound.picking", groupId = "wms-picking-pack-group")
    public void onPackingReadyEvent(
            @Payload String rawPayload,
            @Header(name = "eventId", required = false) String headerEventId,
            @Header(name = "tenantId", required = false) String headerTenantId,
            @Header(name = "eventType", required = false) String headerEventType) {
        try {
            Map<String, Object> payload = objectMapper.readValue(rawPayload, new TypeReference<>() {});
            String eventType = headerEventType != null
                    ? headerEventType
                    : String.valueOf(payload.getOrDefault("eventType", ""));

            boolean isSortedReady = "ORDER_SORTED_READY_FOR_PACK".equalsIgnoreCase(eventType);
            boolean isDirectPickReady = "PICK_TASK_COMPLETED".equalsIgnoreCase(eventType)
                    && (payload.get("requiresSorting") == null
                    || !Boolean.parseBoolean(String.valueOf(payload.get("requiresSorting"))));

            if (!isSortedReady && !isDirectPickReady) {
                return;
            }

            String orderNumber = payload.get("orderNumber") != null ? String.valueOf(payload.get("orderNumber")) : null;
            if (orderNumber == null || orderNumber.isBlank() || "null".equalsIgnoreCase(orderNumber)
                    || orderNumber.startsWith("BATCH_") || orderNumber.startsWith("ZONE_") || orderNumber.startsWith("CLUSTER_")) {
                return;
            }

            String tenantId = headerTenantId != null
                    ? headerTenantId
                    : String.valueOf(payload.get("tenantId"));
            String warehouseId = String.valueOf(payload.get("warehouseId"));
            String eventId = headerEventId != null
                    ? headerEventId
                    : "pack:order:" + orderNumber;

            if (!idempotencyService.tryAcquireEvent(tenantId, eventId)) {
                log.info("Skipping duplicate pack queue event tenant={} order={}", tenantId, orderNumber);
                return;
            }

            TenantContext.setTenantId(tenantId);
            TenantContext.setWarehouseId(warehouseId);

            OpenPackSessionRequest req = OpenPackSessionRequest.builder()
                    .orderNumber(orderNumber)
                    .waveNumber(payload.get("waveNumber") != null ? String.valueOf(payload.get("waveNumber")) : null)
                    .sortSessionNumber(payload.get("sessionNumber") != null ? String.valueOf(payload.get("sessionNumber")) : null)
                    .customerCode(payload.get("customerCode") != null ? String.valueOf(payload.get("customerCode")) : null)
                    .packStationCode(payload.get("packStationCode") != null ? String.valueOf(payload.get("packStationCode")) : "PACK-STN-01")
                    .stagingDockCode(payload.get("stagingOrPackLocationCode") != null ? String.valueOf(payload.get("stagingOrPackLocationCode")) : "STAGE-OUT-01")
                    .build();

            packingService.openPackSession(req);
            log.info("Auto-queued PackOrderSession for tenant={} order={}", tenantId, orderNumber);

        } catch (Exception ex) {
            log.warn("Deferred auto-queue for packing (items/cartonization may not be finalized yet): {}", ex.getMessage());
        } finally {
            TenantContext.clear();
        }
    }
}