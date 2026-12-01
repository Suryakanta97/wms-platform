package com.wms.picking.sorting.messaging;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.wms.common.idempotency.IdempotencyService;
import com.wms.common.tenant.TenantContext;
import com.wms.picking.sorting.dto.CreateSortSessionRequest;
import com.wms.picking.sorting.service.SortingService;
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
public class PickingSortEventConsumer {

    private final SortingService sortingService;
    private final IdempotencyService idempotencyService;
    private final ObjectMapper objectMapper;

    @KafkaListener(topics = "wms.outbound.picking", groupId = "wms-picking-sort-group")
    public void onPickingEvent(
            @Payload String rawPayload,
            @Header(name = "eventId", required = false) String headerEventId,
            @Header(name = "tenantId", required = false) String headerTenantId,
            @Header(name = "eventType", required = false) String headerEventType) {
        try {
            Map<String, Object> payload = objectMapper.readValue(rawPayload, new TypeReference<>() {});
            String eventType = headerEventType != null
                    ? headerEventType
                    : String.valueOf(payload.getOrDefault("eventType", ""));

            if (!"PICK_TASK_COMPLETED".equalsIgnoreCase(eventType)) {
                return;
            }

            boolean requiresSorting = payload.get("requiresSorting") != null
                    && Boolean.parseBoolean(String.valueOf(payload.get("requiresSorting")));
            if (!requiresSorting) {
                return;
            }

            String tenantId = headerTenantId != null
                    ? headerTenantId
                    : String.valueOf(payload.get("tenantId"));
            String warehouseId = String.valueOf(payload.get("warehouseId"));
            String waveNumber = String.valueOf(payload.get("waveNumber"));
            String eventId = headerEventId != null
                    ? headerEventId
                    : "sort:wave:" + waveNumber;

            if (!idempotencyService.tryAcquireEvent(tenantId, eventId)) {
                log.info("Skipping duplicate sort trigger for tenant={} wave={}", tenantId, waveNumber);
                return;
            }

            TenantContext.setTenantId(tenantId);
            TenantContext.setWarehouseId(warehouseId);

            CreateSortSessionRequest req = CreateSortSessionRequest.builder()
                    .waveNumber(waveNumber)
                    .sortMode("BY_ORDER")
                    .putWallOrSorterId("PUTWALL-01")
                    .packStationCode("PACK-STN-01")
                    .build();

            sortingService.createSortSession(req);
            log.info("Auto-created put-wall SortSession for tenant={} wave={}", tenantId, waveNumber);

        } catch (Exception ex) {
            log.error("Failed processing PICK_TASK_COMPLETED for sorting: {}", ex.getMessage(), ex);
            throw new IllegalStateException("Sorting event processing failed", ex);
        } finally {
            TenantContext.clear();
        }
    }
}