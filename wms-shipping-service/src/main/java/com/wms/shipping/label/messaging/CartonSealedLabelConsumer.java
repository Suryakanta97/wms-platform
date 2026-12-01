package com.wms.shipping.label.messaging;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.wms.common.idempotency.IdempotencyService;
import com.wms.common.tenant.TenantContext;
import com.wms.shipping.label.dto.GenerateCartonOrShippingLabelRequest;
import com.wms.shipping.label.service.LabelManagementService;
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
public class CartonSealedLabelConsumer {

    private final LabelManagementService labelService;
    private final IdempotencyService idempotencyService;
    private final ObjectMapper objectMapper;

    @KafkaListener(topics = "wms.outbound.picking", groupId = "wms-shipping-label-group")
    public void onPackingEvent(
            @Payload String rawPayload,
            @Header(name = "eventId", required = false) String headerEventId,
            @Header(name = "tenantId", required = false) String headerTenantId,
            @Header(name = "eventType", required = false) String headerEventType) {
        try {
            Map<String, Object> payload = objectMapper.readValue(rawPayload, new TypeReference<>() {});
            String eventType = headerEventType != null
                    ? headerEventType
                    : String.valueOf(payload.getOrDefault("eventType", ""));

            if (!"CARTON_SEALED".equalsIgnoreCase(eventType)) {
                return;
            }

            String tenantId = headerTenantId != null
                    ? headerTenantId
                    : String.valueOf(payload.get("tenantId"));
            String warehouseId = String.valueOf(payload.get("warehouseId"));
            String cartonLpn = String.valueOf(payload.get("cartonLpn"));
            String eventId = headerEventId != null
                    ? headerEventId
                    : "label:carton:" + cartonLpn;

            if (!idempotencyService.tryAcquireEvent(tenantId, eventId)) {
                log.info("Skipping duplicate CARTON_SEALED label generation tenant={} carton={}", tenantId, cartonLpn);
                return;
            }

            TenantContext.setTenantId(tenantId);
            TenantContext.setWarehouseId(warehouseId);

            GenerateCartonOrShippingLabelRequest req = GenerateCartonOrShippingLabelRequest.builder()
                    .labelType("SHIPPING_LABEL")
                    .orderNumber(payload.get("orderNumber") != null ? String.valueOf(payload.get("orderNumber")) : null)
                    .waveNumber(payload.get("waveNumber") != null ? String.valueOf(payload.get("waveNumber")) : null)
                    .packSessionNumber(payload.get("sessionNumber") != null ? String.valueOf(payload.get("sessionNumber")) : null)
                    .customerCode(payload.get("customerCode") != null ? String.valueOf(payload.get("customerCode")) : null)
                    .cartonLpn(cartonLpn)
                    .sscc18Barcode(payload.get("sscc18Barcode") != null ? String.valueOf(payload.get("sscc18Barcode")) : null)
                    .carrierCode(payload.get("carrierCode") != null ? String.valueOf(payload.get("carrierCode")) : null)
                    .stagingDockCode(payload.get("stagingDockCode") != null ? String.valueOf(payload.get("stagingDockCode")) : "STAGE-OUT-01")
                    .sealNumber(payload.get("sealNumber") != null ? String.valueOf(payload.get("sealNumber")) : null)
                    .cartonSequence(payload.get("cartonSequence") != null
                            ? Integer.parseInt(String.valueOf(payload.get("cartonSequence")))
                            : 1)
                    .grossWeightKg(payload.get("grossWeightKg") != null
                            ? Double.parseDouble(String.valueOf(payload.get("grossWeightKg")))
                            : 0.0)
                    .autoQueuePrint(true)
                    .operatorId("KAFKA_LABEL_ENGINE")
                    .build();

            labelService.generateCartonOrShippingLabel(req);
            log.info("Auto-generated shipping ZPL label for tenant={} cartonLpn={}", tenantId, cartonLpn);

        } catch (Exception ex) {
            log.error("Failed processing CARTON_SEALED label generation: {}", ex.getMessage(), ex);
            throw new IllegalStateException("Label generation consumer failed", ex);
        } finally {
            TenantContext.clear();
        }
    }
}