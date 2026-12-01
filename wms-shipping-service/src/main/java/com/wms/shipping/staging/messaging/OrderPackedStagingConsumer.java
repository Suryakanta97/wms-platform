package com.wms.shipping.staging.messaging;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.wms.common.idempotency.IdempotencyService;
import com.wms.common.tenant.TenantContext;
import com.wms.shipping.staging.dto.CreateStagingManifestRequest;
import com.wms.shipping.staging.dto.CreateStagingManifestRequest.ExpectedUnitInput;
import com.wms.shipping.staging.service.ShipmentStagingService;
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
public class OrderPackedStagingConsumer {

    private final ShipmentStagingService stagingService;
    private final IdempotencyService idempotencyService;
    private final ObjectMapper objectMapper;

    @KafkaListener(topics = "wms.outbound.picking", groupId = "wms-shipping-staging-group")
    public void onOrderPackedEvent(
            @Payload String rawPayload,
            @Header(name = "eventId", required = false) String headerEventId,
            @Header(name = "tenantId", required = false) String headerTenantId,
            @Header(name = "eventType", required = false) String headerEventType) {
        try {
            Map<String, Object> payload = objectMapper.readValue(rawPayload, new TypeReference<>() {});
            String eventType = headerEventType != null
                    ? headerEventType
                    : String.valueOf(payload.getOrDefault("eventType", ""));

            if (!"ORDER_PACKED".equalsIgnoreCase(eventType)) {
                return;
            }

            String tenantId = headerTenantId != null
                    ? headerTenantId
                    : String.valueOf(payload.get("tenantId"));
            String warehouseId = String.valueOf(payload.get("warehouseId"));
            String orderNumber = String.valueOf(payload.get("orderNumber"));
            String eventId = headerEventId != null
                    ? headerEventId
                    : "stage:order:" + orderNumber;

            if (!idempotencyService.tryAcquireEvent(tenantId, eventId)) {
                log.info("Skipping duplicate ORDER_PACKED staging event tenant={} order={}", tenantId, orderNumber);
                return;
            }

            TenantContext.setTenantId(tenantId);
            TenantContext.setWarehouseId(warehouseId);

            String stagingLane = payload.get("stagingDockCode") != null
                    && !"null".equalsIgnoreCase(String.valueOf(payload.get("stagingDockCode")))
                    ? String.valueOf(payload.get("stagingDockCode"))
                    : "STAGE-OUT-01";
            String waveNumber = payload.get("waveNumber") != null ? String.valueOf(payload.get("waveNumber")) : null;
            String customerCode = payload.get("customerCode") != null ? String.valueOf(payload.get("customerCode")) : null;
            String carrierCode = payload.get("carrierCode") != null ? String.valueOf(payload.get("carrierCode")) : null;

            List<ExpectedUnitInput> units = new ArrayList<>();
            if (payload.get("cartonLpns") instanceof List<?> lpns) {
                for (Object lpnObj : lpns) {
                    units.add(ExpectedUnitInput.builder()
                            .handlingUnitLpn(String.valueOf(lpnObj))
                            .unitType("CARTON")
                            .orderNumber(orderNumber)
                            .waveNumber(waveNumber)
                            .customerCode(customerCode)
                            .build());
                }
            }

            if (units.isEmpty()) {
                log.warn("ORDER_PACKED for order={} contained no cartonLpns", orderNumber);
                return;
            }

            CreateStagingManifestRequest req = CreateStagingManifestRequest.builder()
                    .stagingMode("BY_DOCK")
                    .stagingLocationCode(stagingLane)
                    .carrierCode(carrierCode)
                    .customerCode(customerCode)
                    .orderNumbers(List.of(orderNumber))
                    .expectedUnits(units)
                    .build();

            stagingService.createOrAppendStagingManifest(req);
            log.info("Registered {} packed carton(s) into staging lane {} for tenant={} order={}",
                    units.size(), stagingLane, tenantId, orderNumber);

        } catch (Exception ex) {
            log.error("Failed processing ORDER_PACKED for staging: {}", ex.getMessage(), ex);
            throw new IllegalStateException("Staging event processing failed", ex);
        } finally {
            TenantContext.clear();
        }
    }
}