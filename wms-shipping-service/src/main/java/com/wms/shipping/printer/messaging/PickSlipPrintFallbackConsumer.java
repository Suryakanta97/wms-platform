package com.wms.shipping.printer.messaging;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.wms.common.idempotency.IdempotencyService;
import com.wms.common.tenant.TenantContext;
import com.wms.shipping.printer.dto.SubmitRawPrintJobRequest;
import com.wms.shipping.printer.service.PrinterSpoolerService;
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
public class PickSlipPrintFallbackConsumer {

    private final PrinterSpoolerService printerSpoolerService;
    private final IdempotencyService idempotencyService;
    private final ObjectMapper objectMapper;

    @SuppressWarnings("unchecked")
    @KafkaListener(topics = "wms.outbound.picking", groupId = "wms-shipping-pickslip-printer-group")
    public void onPickSlipGenerated(
            @Payload String rawPayload,
            @Header(name = "eventId", required = false) String headerEventId,
            @Header(name = "tenantId", required = false) String headerTenantId,
            @Header(name = "eventType", required = false) String headerEventType) {
        try {
            Map<String, Object> payload = objectMapper.readValue(rawPayload, Map.class);
            String eventType = headerEventType != null
                    ? headerEventType
                    : String.valueOf(payload.getOrDefault("eventType", ""));

            if (!"PICK_SLIP_GENERATED".equalsIgnoreCase(eventType)) {
                return;
            }

            boolean alreadySpooled = Boolean.parseBoolean(
                    String.valueOf(payload.getOrDefault("alreadySpooled", "false")));
            if (alreadySpooled) {
                return;
            }

            String tenantId = headerTenantId != null
                    ? headerTenantId
                    : String.valueOf(payload.get("tenantId"));
            String warehouseId = String.valueOf(payload.get("warehouseId"));
            String slipNo = String.valueOf(payload.getOrDefault("pickSlipNumber", rawPayload.hashCode()));
            String eventId = headerEventId != null
                    ? "spool-pickslip:" + headerEventId
                    : "spool-pickslip:" + slipNo;

            if (!idempotencyService.tryAcquireEvent(tenantId, eventId)) {
                return;
            }

            TenantContext.setTenantId(tenantId);
            TenantContext.setWarehouseId(warehouseId);

            SubmitRawPrintJobRequest printReq = SubmitRawPrintJobRequest.builder()
                    .labelType("PICK_SLIP")
                    .orderNumber(slipNo)
                    .sourceStationCode(String.valueOf(payload.getOrDefault("printWorkstationId", "PICK-DESK-01")))
                    .formatLanguage("RAW_TEXT")
                    .copies(1)
                    .rawPrintPayload(String.valueOf(payload.getOrDefault("printableHandoverSheet", "")))
                    .operatorId("PICK_SLIP_EVENT_RELAY")
                    .metadata(Map.of("pickSlipNumber", slipNo, "documentType", "PICK_SLIP"))
                    .build();

            printerSpoolerService.submitAndDispatchPrintJob(printReq);
        } catch (Exception ex) {
            log.warn("Async PickSlip print spool fallback skipped: {}", ex.getMessage());
        } finally {
            TenantContext.clear();
        }
    }
}