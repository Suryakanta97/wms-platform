package com.wms.picking.pickslip.client;

import com.wms.picking.pickslip.model.PickSlipDocument;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;

import java.util.LinkedHashMap;
import java.util.Map;

@Slf4j
@Component
public class PickSlipPrinterSpoolClient {

    public record SpoolDispatchResult(
            boolean spooled,
            String spoolJobNumber,
            String printerCode,
            String errorMessage
    ) {}

    private final RestClient shippingClient;

    public PickSlipPrinterSpoolClient(
            @Value("${wms.services.shipping-url:http://localhost:8089}") String shippingUrl) {
        this.shippingClient = RestClient.builder().baseUrl(shippingUrl).build();
    }

    @SuppressWarnings("unchecked")
    public SpoolDispatchResult spoolPickSlipToPrinter(
            String tenantId,
            String warehouseId,
            PickSlipDocument slip,
            String workstationId,
            String preferredPrinterCode,
            int copies,
            String operatorId) {

        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("documentType", "PICK_SLIP");
        payload.put("referenceDocumentType", "PICK_SLIP");
        payload.put("referenceDocumentNumber", slip.getPickSlipNumber());
        payload.put("workstationId", workstationId != null && !workstationId.isBlank() ? workstationId : "PICK-DESK-01");
        if (preferredPrinterCode != null && !preferredPrinterCode.isBlank()) {
            payload.put("printerCode", preferredPrinterCode.trim().toUpperCase());
        }
        payload.put("templateLanguage", "RAW_TEXT");
        payload.put("rawPayload", slip.getPrintableHandoverSheet());
        payload.put("copies", Math.max(1, copies));
        payload.put("requestedByOperatorId", operatorId != null && !operatorId.isBlank() ? operatorId : "PICK_DISPATCHER");

        try {
            Map<String, Object> response = shippingClient.post()
                    .uri("/api/v1/shipping/printers/spool")
                    .contentType(MediaType.APPLICATION_JSON)
                    .header("X-Tenant-Id", tenantId)
                    .header("X-Warehouse-Id", warehouseId)
                    .body(payload)
                    .retrieve()
                    .body(Map.class);

            if (response != null && response.get("data") instanceof Map<?, ?> dataMap) {
                String jobNo = dataMap.get("spoolJobNumber") != null
                        ? String.valueOf(dataMap.get("spoolJobNumber"))
                        : "SPL-PICKSLIP-QUEUED";
                String printer = dataMap.get("printerCode") != null
                        ? String.valueOf(dataMap.get("printerCode"))
                        : preferredPrinterCode;
                return new SpoolDispatchResult(true, jobNo, printer, null);
            }
            return new SpoolDispatchResult(true, "SPL-PICKSLIP-QUEUED", preferredPrinterCode, null);
        } catch (Exception ex) {
            log.warn("Synchronous PickSlip spooling fallback for {} (will retry via Kafka): {}",
                    slip.getPickSlipNumber(), ex.getMessage());
            return new SpoolDispatchResult(false, null, preferredPrinterCode, ex.getMessage());
        }
    }
}