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
public class LabelPrintSpoolConsumer {

    private final PrinterSpoolerService spoolerService;
    private final IdempotencyService idempotencyService;
    private final ObjectMapper objectMapper;

    @SuppressWarnings("unchecked")
    @KafkaListener(topics = "wms.outbound.shipping", groupId = "wms-shipping-printer-group")
    public void onLabelSpoolEvent(
            @Payload String rawPayload,
            @Header(name = "eventId", required = false) String headerEventId,
            @Header(name = "tenantId", required = false) String headerTenantId,
            @Header(name = "eventType", required = false) String headerEventType) {
        try {
            Map<String, Object> payload = objectMapper.readValue(rawPayload, Map.class);
            String eventType = headerEventType != null
                    ? headerEventType
                    : String.valueOf(payload.getOrDefault("eventType", ""));

            if (!"LABEL_GENERATED".equalsIgnoreCase(eventType)
                    && !"PALLET_LABEL_GENERATED".equalsIgnoreCase(eventType)
                    && !"LABEL_REPRINTED".equalsIgnoreCase(eventType)) {
                return;
            }

            String status = payload.get("status") != null ? String.valueOf(payload.get("status")) : "QUEUED_FOR_PRINT";
            if ("GENERATED".equalsIgnoreCase(status)) {
                return; // Label was generated in preview-only mode without auto-print queueing
            }

            String tenantId = headerTenantId != null
                    ? headerTenantId
                    : String.valueOf(payload.get("tenantId"));
            String warehouseId = String.valueOf(payload.get("warehouseId"));
            String labelNumber = String.valueOf(payload.get("labelNumber"));
            String eventId = headerEventId != null
                    ? "spool:" + headerEventId
                    : "spool:" + eventType + ":" + labelNumber;

            if (!idempotencyService.tryAcquireEvent(tenantId, eventId)) {
                return;
            }

            TenantContext.setTenantId(tenantId);
            TenantContext.setWarehouseId(warehouseId);

            String targetPrinter = payload.get("targetPrinterId") != null
                    ? String.valueOf(payload.get("targetPrinterId"))
                    : null;

            SubmitRawPrintJobRequest jobReq = SubmitRawPrintJobRequest.builder()
                    .labelNumber(labelNumber)
                    .targetPrinterCode(targetPrinter)
                    .copies(1)
                    .operatorId("KAFKA_SPOOLER")
                    .build();

            spoolerService.submitAndDispatchPrintJob(jobReq);
            log.info("Auto-spooled label {} to printer {} for tenant={}", labelNumber, targetPrinter, tenantId);

        } catch (Exception ex) {
            log.warn("Deferred auto-spooling for label (printer device may not be registered yet): {}", ex.getMessage());
        } finally {
            TenantContext.clear();
        }
    }
}