package com.wms.shipping.dispatch.messaging;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.wms.common.idempotency.IdempotencyService;
import com.wms.common.tenant.TenantContext;
import com.wms.shipping.dispatch.dto.PrepareShipmentDispatchRequest;
import com.wms.shipping.dispatch.service.ShipmentReleaseService;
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
public class LoadingVerifiedDispatchConsumer {

    private final ShipmentReleaseService releaseService;
    private final IdempotencyService idempotencyService;
    private final ObjectMapper objectMapper;

    @KafkaListener(topics = "wms.outbound.shipping", groupId = "wms-shipping-dispatch-group")
    public void onLoadingVerifiedEvent(
            @Payload String rawPayload,
            @Header(name = "eventId", required = false) String headerEventId,
            @Header(name = "tenantId", required = false) String headerTenantId,
            @Header(name = "eventType", required = false) String headerEventType) {
        try {
            Map<String, Object> payload = objectMapper.readValue(rawPayload, new TypeReference<>() {});
            String eventType = headerEventType != null
                    ? headerEventType
                    : String.valueOf(payload.getOrDefault("eventType", ""));

            if (!"LOADING_VERIFIED_AND_SEALED".equalsIgnoreCase(eventType)) {
                return;
            }

            String tenantId = headerTenantId != null
                    ? headerTenantId
                    : String.valueOf(payload.get("tenantId"));
            String warehouseId = String.valueOf(payload.get("warehouseId"));
            String loadNumber = String.valueOf(payload.get("loadNumber"));
            String eventId = headerEventId != null
                    ? headerEventId
                    : "dispatch:prepare:" + loadNumber;

            if (!idempotencyService.tryAcquireEvent(tenantId, eventId)) {
                log.info("Skipping duplicate LOADING_VERIFIED_AND_SEALED event tenant={} load={}", tenantId, loadNumber);
                return;
            }

            TenantContext.setTenantId(tenantId);
            TenantContext.setWarehouseId(warehouseId);

            PrepareShipmentDispatchRequest req = PrepareShipmentDispatchRequest.builder()
                    .loadNumber(loadNumber)
                    .requireAllUnitsLabeled(true)
                    .requireEWayBill(false)
                    .operatorId("KAFKA_DISPATCH_PREP")
                    .build();

            releaseService.prepareAndValidateDispatch(req);
            log.info("Auto-prepared and validated ShipmentDispatch for tenant={} load={}", tenantId, loadNumber);

        } catch (Exception ex) {
            log.error("Failed preparing ShipmentDispatch from LOADING_VERIFIED_AND_SEALED: {}", ex.getMessage(), ex);
            throw new IllegalStateException("Dispatch preparation event consumer failed", ex);
        } finally {
            TenantContext.clear();
        }
    }
}