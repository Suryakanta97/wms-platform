package com.wms.picking.execution.messaging;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.wms.common.idempotency.IdempotencyService;
import com.wms.common.tenant.TenantContext;
import com.wms.picking.execution.dto.GeneratePickTasksRequest;
import com.wms.picking.execution.dto.PickAllocationInput;
import com.wms.picking.execution.service.PickingExecutionService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.messaging.handler.annotation.Header;
import org.springframework.messaging.handler.annotation.Payload;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

@Slf4j
@Component
@RequiredArgsConstructor
public class WaveReleaseEventConsumer {

    private final PickingExecutionService pickingService;
    private final IdempotencyService idempotencyService;
    private final ObjectMapper objectMapper;

    @KafkaListener(topics = "wms.outbound.orders", groupId = "wms-picking-service-group")
    public void onOutboundOrderEvent(
            @Payload String rawPayload,
            @Header(name = "eventId", required = false) String headerEventId,
            @Header(name = "tenantId", required = false) String headerTenantId,
            @Header(name = "eventType", required = false) String headerEventType) {
        try {
            Map<String, Object> payload = objectMapper.readValue(rawPayload, new TypeReference<>() {});
            String eventType = headerEventType != null
                    ? headerEventType
                    : String.valueOf(payload.getOrDefault("eventType", ""));

            if (!"WAVE_RELEASED".equalsIgnoreCase(eventType)) {
                return;
            }

            String tenantId = headerTenantId != null
                    ? headerTenantId
                    : String.valueOf(payload.get("tenantId"));
            String warehouseId = String.valueOf(payload.get("warehouseId"));
            String waveNumber = String.valueOf(payload.get("waveNumber"));
            String eventId = headerEventId != null
                    ? headerEventId
                    : "pick:wave:" + waveNumber;

            if (!idempotencyService.tryAcquireEvent(tenantId, eventId)) {
                log.info("Skipping duplicate WAVE_RELEASED event tenant={} wave={}", tenantId, waveNumber);
                return;
            }

            TenantContext.setTenantId(tenantId);
            TenantContext.setWarehouseId(warehouseId);

            List<PickAllocationInput> allocations = new ArrayList<>();
            if (payload.get("allocations") instanceof List<?> rawList) {
                for (Object item : rawList) {
                    if (item instanceof Map<?, ?> row) {
                        allocations.add(PickAllocationInput.builder()
                                .allocationNumber(row.get("allocationNumber") != null ? String.valueOf(row.get("allocationNumber")) : null)
                                .orderNumber(String.valueOf(row.get("orderNumber")))
                                .lineNumber(Integer.parseInt(String.valueOf(row.get("lineNumber"))))
                                .customerCode(row.get("customerCode") != null ? String.valueOf(row.get("customerCode")) : null)
                                .skuCode(String.valueOf(row.get("skuCode")))
                                .uom(row.get("uom") != null ? String.valueOf(row.get("uom")) : "EACH")
                                .locationCode(String.valueOf(row.get("locationCode")))
                                .lpn(String.valueOf(row.get("lpn")))
                                .lotNumber(row.get("lotNumber") != null ? String.valueOf(row.get("lotNumber")) : "NONE")
                                .allocatedQty(Double.parseDouble(String.valueOf(row.get("allocatedQty"))))
                                .build());
                    }
                }
            }

            if (allocations.isEmpty()) {
                log.warn("WAVE_RELEASED for wave={} contained zero allocations", waveNumber);
                return;
            }

            GeneratePickTasksRequest req = GeneratePickTasksRequest.builder()
                    .waveNumber(waveNumber)
                    .pickMode(String.valueOf(payload.getOrDefault("waveType", "BATCH_PICK")))
                    .priority(String.valueOf(payload.getOrDefault("priority", "NORMAL")))
                    .stagingOrPackLocationCode(String.valueOf(payload.getOrDefault("stagingDockCode", "STAGE-OUT-01")))
                    .allocations(allocations)
                    .build();

            pickingService.generatePickTasks(req);
            log.info("Generated pick tasks for tenant={} wave={}", tenantId, waveNumber);

        } catch (Exception ex) {
            log.error("Failed processing WAVE_RELEASED event: {}", ex.getMessage(), ex);
            throw new IllegalStateException("Wave release event processing failed", ex);
        } finally {
            TenantContext.clear();
        }
    }
}