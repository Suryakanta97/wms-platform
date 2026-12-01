package com.wms.shipping.edi.messaging;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.wms.common.idempotency.IdempotencyService;
import com.wms.common.tenant.TenantContext;
import com.wms.shipping.edi.dto.GenerateOutboundEdiRequest;
import com.wms.shipping.edi.service.EdiCarrierIntegrationService;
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
public class ShipmentDispatchedEdiConsumer {

    private final EdiCarrierIntegrationService ediService;
    private final IdempotencyService idempotencyService;
    private final ObjectMapper objectMapper;

    @SuppressWarnings("unchecked")
    @KafkaListener(topics = "wms.outbound.shipping", groupId = "wms-shipping-edi-group")
    public void onShipmentDispatched(
            @Payload String rawPayload,
            @Header(name = "eventId", required = false) String headerEventId,
            @Header(name = "tenantId", required = false) String headerTenantId,
            @Header(name = "eventType", required = false) String headerEventType) {
        try {
            Map<String, Object> payload = objectMapper.readValue(rawPayload, Map.class);
            String eventType = headerEventType != null
                    ? headerEventType
                    : String.valueOf(payload.getOrDefault("eventType", ""));

            if (!"SHIPMENT_DISPATCHED".equalsIgnoreCase(eventType)) {
                return;
            }

            String tenantId = headerTenantId != null
                    ? headerTenantId
                    : String.valueOf(payload.get("tenantId"));
            String warehouseId = String.valueOf(payload.get("warehouseId"));
            String shipmentNumber = String.valueOf(payload.get("shipmentNumber"));
            String eventId = headerEventId != null
                    ? "edi:" + headerEventId
                    : "edi:dispatch:" + shipmentNumber;

            if (!idempotencyService.tryAcquireEvent(tenantId, eventId)) {
                return;
            }

            TenantContext.setTenantId(tenantId);
            TenantContext.setWarehouseId(warehouseId);

            GenerateOutboundEdiRequest req = GenerateOutboundEdiRequest.builder()
                    .shipmentNumber(shipmentNumber)
                    .transactionSetCode("ALL")
                    .operatorId("KAFKA_EDI_ENGINE")
                    .build();

            ediService.generateOutboundShippingEdi(req);
            log.info("Auto-generated EDI 856 ASN & EDI 945 Shipping Advice for tenant={} shipment={}",
                    tenantId, shipmentNumber);

        } catch (Exception ex) {
            log.error("Failed auto-generating outbound EDI on SHIPMENT_DISPATCHED: {}", ex.getMessage(), ex);
            throw new IllegalStateException("Outbound EDI generation consumer failed", ex);
        } finally {
            TenantContext.clear();
        }
    }
}