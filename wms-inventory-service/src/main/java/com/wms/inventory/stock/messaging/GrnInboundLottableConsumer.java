package com.wms.inventory.stock.messaging;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.wms.common.idempotency.IdempotencyService;
import com.wms.common.tenant.TenantContext;
import com.wms.inventory.stock.service.InventoryManagementService;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.messaging.handler.annotation.Header;
import org.springframework.messaging.handler.annotation.Payload;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;

import java.time.LocalDate;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

@Slf4j
@Component
public class GrnInboundLottableConsumer {

    private final InventoryManagementService inventoryService;
    private final IdempotencyService idempotencyService;
    private final ObjectMapper objectMapper;
    private final RestClient inboundClient;

    public GrnInboundLottableConsumer(
            InventoryManagementService inventoryService,
            IdempotencyService idempotencyService,
            ObjectMapper objectMapper,
            @Value("${wms.services.inbound-url:http://localhost:8084}") String inboundUrl) {
        this.inventoryService = inventoryService;
        this.idempotencyService = idempotencyService;
        this.objectMapper = objectMapper;
        this.inboundClient = RestClient.builder().baseUrl(inboundUrl).build();
    }

    @SuppressWarnings("unchecked")
    @KafkaListener(topics = "wms.inbound.events", groupId = "wms-inventory-grn-lottable-group")
    public void onInboundGrnEvent(
            @Payload String rawPayload,
            @Header(name = "eventId", required = false) String headerEventId,
            @Header(name = "tenantId", required = false) String headerTenantId,
            @Header(name = "eventType", required = false) String headerEventType) {
        try {
            Map<String, Object> payload = objectMapper.readValue(rawPayload, Map.class);
            String eventType = headerEventType != null
                    ? headerEventType
                    : String.valueOf(payload.getOrDefault("eventType", ""));

            if (!"GRN_LINE_RECEIVED".equalsIgnoreCase(eventType)
                    && !"GRN_COMPLETED".equalsIgnoreCase(eventType)) {
                return;
            }

            if (Boolean.parseBoolean(String.valueOf(payload.getOrDefault("alreadySyncedToInventory", "false")))) {
                return;
            }

            String tenantId = headerTenantId != null
                    ? headerTenantId
                    : String.valueOf(payload.get("tenantId"));
            String warehouseId = String.valueOf(payload.get("warehouseId"));
            String grnNo = String.valueOf(payload.getOrDefault("grnNumber", "GRN"));
            String lpn = String.valueOf(payload.getOrDefault("lpn", "LPN-1"));
            String skuCode = String.valueOf(payload.get("skuCode"));

            String eventId = headerEventId != null
                    ? "inv-grn:" + headerEventId
                    : "inv-grn:" + grnNo + ":" + lpn + ":" + skuCode;

            if (!idempotencyService.tryAcquireEvent(tenantId, eventId)) {
                return;
            }

            TenantContext.setTenantId(tenantId);
            TenantContext.setWarehouseId(warehouseId);

            String asnNumber = payload.get("asnNumber") != null ? String.valueOf(payload.get("asnNumber")) : "";
            String ownerCustomerCode = payload.get("ownerCustomerCode") != null
                    ? String.valueOf(payload.get("ownerCustomerCode"))
                    : null;

            Map<String, Object> lottables = new LinkedHashMap<>();
            if (payload.get("lottables") instanceof Map<?, ?> rawMap) {
                rawMap.forEach((k, v) -> lottables.put(String.valueOf(k), v));
            } else if (!asnNumber.isBlank() && !"null".equalsIgnoreCase(asnNumber)) {
                // Enrich 15 lottables from ASN if legacy GRN event omitted inline lottables
                lottables.putAll(fetchLottablesFromAsn(tenantId, warehouseId, asnNumber, skuCode));
            }

            String lotNumber = payload.get("lotNumber") != null
                    ? String.valueOf(payload.get("lotNumber"))
                    : String.valueOf(lottables.getOrDefault("lottable01", "NONE"));

            LocalDate expiryDate = null;
            Object expRaw = payload.get("expiryDate") != null ? payload.get("expiryDate") : lottables.get("lottable05");
            if (expRaw != null && !"null".equalsIgnoreCase(String.valueOf(expRaw)) && !String.valueOf(expRaw).isBlank()) {
                expiryDate = LocalDate.parse(String.valueOf(expRaw));
            }

            double goodQty = payload.get("goodQty") != null ? Double.parseDouble(String.valueOf(payload.get("goodQty"))) : 0.0;
            double damagedQty = payload.get("damagedQty") != null ? Double.parseDouble(String.valueOf(payload.get("damagedQty"))) : 0.0;

            inventoryService.bookInboundReceipt(
                    "GRN",
                    grnNo,
                    ownerCustomerCode,
                    String.valueOf(payload.getOrDefault("locationCode", "DOCK-IN-01")),
                    lpn,
                    skuCode,
                    String.valueOf(payload.getOrDefault("uom", "EACH")),
                    lotNumber,
                    expiryDate,
                    goodQty,
                    damagedQty,
                    String.valueOf(payload.getOrDefault("dispositionStatus", "READY_FOR_PUTAWAY")),
                    String.valueOf(payload.getOrDefault("performedBy", "GRN_KAFKA_BRIDGE")),
                    lottables
            );
        } catch (Exception ex) {
            log.warn("GRN-to-Inventory 15-lottable bridge listener skipped: {}", ex.getMessage());
        } finally {
            TenantContext.clear();
        }
    }

    @SuppressWarnings("unchecked")
    private Map<String, Object> fetchLottablesFromAsn(
            String tenantId, String warehouseId, String asnNumber, String skuCode) {
        try {
            Map<String, Object> resp = inboundClient.get()
                    .uri("/api/v1/inbound/asns/{asnNumber}", asnNumber)
                    .header("X-Tenant-Id", tenantId)
                    .header("X-Warehouse-Id", warehouseId)
                    .retrieve()
                    .body(Map.class);

            if (resp != null && resp.get("data") instanceof Map<?, ?> asnData
                    && asnData.get("lines") instanceof List<?> lines) {
                for (Object item : lines) {
                    if (item instanceof Map<?, ?> line
                            && skuCode.equalsIgnoreCase(String.valueOf(line.get("skuCode")))
                            && line.get("lottables") instanceof Map<?, ?> lm) {
                        Map<String, Object> result = new LinkedHashMap<>();
                        lm.forEach((k, v) -> result.put(String.valueOf(k), v));
                        return result;
                    }
                }
            }
        } catch (Exception ex) {
            log.debug("ASN lottable enrichment fallback for ASN={} SKU={}: {}", asnNumber, skuCode, ex.getMessage());
        }
        return Map.of();
    }
}
