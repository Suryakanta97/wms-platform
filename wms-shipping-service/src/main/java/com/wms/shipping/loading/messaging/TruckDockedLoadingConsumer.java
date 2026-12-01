package com.wms.shipping.loading.messaging;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.wms.common.idempotency.IdempotencyService;
import com.wms.common.tenant.TenantContext;
import com.wms.shipping.loading.dto.StartLoadingSessionRequest;
import com.wms.shipping.loading.service.LoadingVerificationService;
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
public class TruckDockedLoadingConsumer {

    private final LoadingVerificationService verificationService;
    private final IdempotencyService idempotencyService;
    private final ObjectMapper objectMapper;

    @KafkaListener(topics = "wms.outbound.shipping", groupId = "wms-shipping-loading-group")
    public void onTruckDockedEvent(
            @Payload String rawPayload,
            @Header(name = "eventId", required = false) String headerEventId,
            @Header(name = "tenantId", required = false) String headerTenantId,
            @Header(name = "eventType", required = false) String headerEventType) {
        try {
            Map<String, Object> payload = objectMapper.readValue(rawPayload, new TypeReference<>() {});
            String eventType = headerEventType != null
                    ? headerEventType
                    : String.valueOf(payload.getOrDefault("eventType", ""));

            if (!"TRUCK_DOCKED_FOR_LOADING".equalsIgnoreCase(eventType)) {
                return;
            }

            String status = payload.get("status") != null ? String.valueOf(payload.get("status")) : "";
            if (!"DOCKED_FOR_LOADING".equalsIgnoreCase(status)) {
                return;
            }

            String tenantId = headerTenantId != null
                    ? headerTenantId
                    : String.valueOf(payload.get("tenantId"));
            String warehouseId = String.valueOf(payload.get("warehouseId"));
            String loadNumber = String.valueOf(payload.get("loadNumber"));
            String eventId = headerEventId != null
                    ? headerEventId
                    : "loadverify:" + loadNumber;

            if (!idempotencyService.tryAcquireEvent(tenantId, eventId)) {
                log.info("Skipping duplicate TRUCK_DOCKED_FOR_LOADING event tenant={} load={}", tenantId, loadNumber);
                return;
            }

            TenantContext.setTenantId(tenantId);
            TenantContext.setWarehouseId(warehouseId);

            StartLoadingSessionRequest req = StartLoadingSessionRequest.builder()
                    .loadNumber(loadNumber)
                    .enforceLoadingSequence(false)
                    .build();

            verificationService.startOrGetSession(req);
            log.info("Auto-opened LoadingVerificationSession for tenant={} load={}", tenantId, loadNumber);

        } catch (Exception ex) {
            log.warn("Deferred auto-open for loading verification (planned units may still be attached): {}", ex.getMessage());
        } finally {
            TenantContext.clear();
        }
    }
}