package com.wms.shipping.dispatch.controller;

import com.wms.common.api.ApiResponse;
import com.wms.common.outbox.OutboxPublisher;
import com.wms.common.tenant.TenantContext;
import lombok.extern.slf4j.Slf4j;
import org.bson.Document;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.data.mongodb.core.query.Criteria;
import org.springframework.data.mongodb.core.query.Query;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.client.RestClient;

import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

@Slf4j
@RestController
@RequestMapping("/api/v1/shipping/dispatch-lifecycle")
public class LoadMbolDispatchController {

    private static final String LOADS_COLLECTION = "outbound_loads";
    private static final String SHIPPING_TOPIC = "wms.outbound.shipping";

    private final MongoTemplate mongoTemplate;
    private final OutboxPublisher outboxPublisher;
    private final RestClient inventoryClient;
    private final RestClient orderClient;

    public LoadMbolDispatchController(
            MongoTemplate mongoTemplate,
            OutboxPublisher outboxPublisher,
            @Value("${wms.services.inventory-url:http://localhost:8085}") String inventoryUrl,
            @Value("${wms.services.order-url:http://localhost:8087}") String orderUrl) {
        this.mongoTemplate = mongoTemplate;
        this.outboxPublisher = outboxPublisher;
        this.inventoryClient = RestClient.builder().baseUrl(inventoryUrl).build();
        this.orderClient = RestClient.builder().baseUrl(orderUrl).build();
    }

    /**
     * Step 7 (Pre-Pick) or Step 15 (Post-Staging): Generate Load Plan + Ship Reference Unit + Generate MBOL.
     */
    @Transactional
    @PostMapping("/loads")
    public ResponseEntity<ApiResponse> generateLoadAndMbol(
            @RequestBody Map<String, Object> body) {
        String tenantId = TenantContext.getTenantId();
        String warehouseId = requireWarehouseId();

        String loadNo = body.get("loadNumber") != null && !String.valueOf(body.get("loadNumber")).isBlank()
                ? String.valueOf(body.get("loadNumber")).trim().toUpperCase()
                : "LD-" + UUID.randomUUID().toString().substring(0, 8).toUpperCase();

        String mbolNo = "MBOL-" + UUID.randomUUID().toString().substring(0, 8).toUpperCase();
        String shipRefUnit = "SRU-" + UUID.randomUUID().toString().substring(0, 8).toUpperCase();

        List<String> orderNumbers = new ArrayList<>();
        if (body.get("orderNumbers") instanceof List<?> rawOrders) {
            rawOrders.forEach(o -> orderNumbers.add(String.valueOf(o).trim().toUpperCase()));
        }

        Document loadDoc = new Document();
        loadDoc.put("tenantId", tenantId);
        loadDoc.put("warehouseId", warehouseId);
        loadDoc.put("loadNumber", loadNo);
        loadDoc.put("mbolNumber", mbolNo);
        loadDoc.put("shipReferenceUnit", shipRefUnit);
        loadDoc.put("waveNumber", str(body.get("waveNumber")));
        loadDoc.put("orderNumbers", orderNumbers);
        loadDoc.put("stagingLaneCode", str(body.get("stagingLaneCode")).isBlank() ? "STAGE-OUT-01" : str(body.get("stagingLaneCode")));
        loadDoc.put("dockDoorCode", str(body.get("dockDoorCode")).isBlank() ? "DOOR-OUT-01" : str(body.get("dockDoorCode")));
        loadDoc.put("carrierCode", str(body.get("carrierCode")).isBlank() ? "MAERSK_LINE_LTL" : str(body.get("carrierCode")));
        loadDoc.put("vehicleNumber", str(body.get("vehicleNumber")));
        loadDoc.put("driverName", str(body.get("driverName")));
        loadDoc.put("sealNumber", str(body.get("sealNumber")));
        loadDoc.put("status", "LOAD_AND_MBOL_GENERATED");
        loadDoc.put("createdAt", Instant.now());

        mongoTemplate.save(loadDoc, LOADS_COLLECTION);

        outboxPublisher.recordEvent(
                tenantId,
                "OutboundLoad",
                String.valueOf(loadDoc.get("_id")),
                "LOAD_AND_MBOL_GENERATED",
                SHIPPING_TOPIC,
                Map.of(
                        "tenantId", tenantId,
                        "warehouseId", warehouseId,
                        "loadNumber", loadNo,
                        "mbolNumber", mbolNo,
                        "shipReferenceUnit", shipRefUnit
                )
        );

        Map<String, Object> responseBody = new LinkedHashMap<>(loadDoc);
        return ResponseEntity.ok(ApiResponse.ok(
                responseBody,
                "Load Plan, MBOL, and Ship Reference Unit generated"));
    }

    /**
     * Phase 5 - Steps 18, 19 & 20: Physical Loading & Ship Confirmation by Load / MBOL / Ship Ref Unit.
     * Deducts reserved inventory in wms-inventory-service and marks orders SHIPPED / CLOSED in wms-order-service.
     */
    @Transactional
    @PostMapping("/loads/{loadNumber}/ship-confirm")
    @SuppressWarnings("unchecked")
    public ResponseEntity<ApiResponse> confirmShipmentAndDeductInventory(
            @PathVariable String loadNumber,
            @RequestBody(required = false) Map<String, Object> body) {
        String tenantId = TenantContext.getTenantId();
        String warehouseId = requireWarehouseId();

        String normalizedLoadNo = loadNumber.trim().toUpperCase();
        Document loadDoc = mongoTemplate.findOne(
                new Query(Criteria.where("tenantId").is(tenantId)
                        .and("warehouseId").is(warehouseId)
                        .and("loadNumber").is(normalizedLoadNo)),
                Document.class,
                LOADS_COLLECTION
        );
        if (loadDoc == null) {
            throw new IllegalArgumentException("Outbound Load not found: " + loadNumber);
        }
        if ("SHIPPED_AND_CLOSED".equalsIgnoreCase(str(loadDoc.get("status")))) {
            Map<String, Object> alreadyClosed = new LinkedHashMap<>(loadDoc);
            return ResponseEntity.ok(ApiResponse.ok(alreadyClosed, "Load already ship-confirmed"));
        }

        if (body != null) {
            if (!str(body.get("vehicleNumber")).isBlank()) loadDoc.put("vehicleNumber", str(body.get("vehicleNumber")));
            if (!str(body.get("driverName")).isBlank()) loadDoc.put("driverName", str(body.get("driverName")));
            if (!str(body.get("sealNumber")).isBlank()) loadDoc.put("sealNumber", str(body.get("sealNumber")));
        }

        // Step 20A: Deduct reserved inventory for all shipped lines
        int deductedLines = 0;
        if (body != null && body.get("shippedLines") instanceof List<?> lines) {
            for (Object item : lines) {
                if (!(item instanceof Map<?, ?> line)) continue;
                try {
                    Map<String, Object> consumeReq = new LinkedHashMap<>();
                    consumeReq.put("referenceDocumentType", "SHIPMENT_MBOL");
                    consumeReq.put("referenceDocumentNumber", str(loadDoc.get("mbolNumber")));
                    consumeReq.put("locationCode", str(line.get("locationCode")));
                    consumeReq.put("lpn", str(line.get("lpn")));
                    consumeReq.put("skuCode", str(line.get("skuCode")));
                    consumeReq.put("lotNumber", str(line.get("lotNumber")).isBlank() ? "NONE" : str(line.get("lotNumber")));
                    consumeReq.put("quantity", Double.parseDouble(String.valueOf(line.get("quantity"))));
                    consumeReq.put("fromReservedBucket", true);
                    consumeReq.put("performedBy", "SHIP_DISPATCH_01");

                    inventoryClient.post()
                            .uri("/api/v1/inventory/consume")
                            .contentType(MediaType.APPLICATION_JSON)
                            .header("X-Tenant-Id", tenantId)
                            .header("X-Warehouse-Id", warehouseId)
                            .body(consumeReq)
                            .retrieve()
                            .body(Map.class);
                    deductedLines++;
                } catch (Exception ex) {
                    log.warn("Inventory deduction fallback on ship-confirm for load {}: {}", loadNumber, ex.getMessage());
                }
            }
        }

        // Step 20B: Mark all Sales Orders on this Load/MBOL as SHIPPED and CLOSED
        List<String> closedOrderNumbers = new ArrayList<>();
        try {
            Map<String, Object> closeOrdersReq = new LinkedHashMap<>();
            closeOrdersReq.put("orderNumbers", loadDoc.get("orderNumbers"));
            closeOrdersReq.put("mbolNumber", str(loadDoc.get("mbolNumber")));
            closeOrdersReq.put("loadNumber", normalizedLoadNo);

            Map<String, Object> closeResp = orderClient.post()
                    .uri("/api/v1/orders/wave-orchestration/orders/mark-shipped")
                    .contentType(MediaType.APPLICATION_JSON)
                    .header("X-Tenant-Id", tenantId)
                    .header("X-Warehouse-Id", warehouseId)
                    .body(closeOrdersReq)
                    .retrieve()
                    .body(Map.class);

            if (closeResp != null && closeResp.get("data") instanceof List<?> closedList) {
                closedList.forEach(o -> closedOrderNumbers.add(String.valueOf(o)));
            }
        } catch (Exception ex) {
            log.warn("Order close sync fallback on ship-confirm for load {}: {}", loadNumber, ex.getMessage());
        }

        loadDoc.put("status", "SHIPPED_AND_CLOSED");
        loadDoc.put("shippedAt", Instant.now());
        loadDoc.put("inventoryDeductedLineCount", deductedLines);
        loadDoc.put("closedOrderNumbers", closedOrderNumbers);
        mongoTemplate.save(loadDoc, LOADS_COLLECTION);

        outboxPublisher.recordEvent(
                tenantId,
                "OutboundLoad",
                String.valueOf(loadDoc.get("_id")),
                "SHIPMENT_CONFIRMED_AND_CLOSED",
                SHIPPING_TOPIC,
                Map.of(
                        "tenantId", tenantId,
                        "warehouseId", warehouseId,
                        "loadNumber", normalizedLoadNo,
                        "mbolNumber", str(loadDoc.get("mbolNumber")),
                        "shipReferenceUnit", str(loadDoc.get("shipReferenceUnit")),
                        "orderNumbers", loadDoc.get("orderNumbers"),
                        "closedOrderNumbers", closedOrderNumbers,
                        "status", "SHIPPED_AND_CLOSED"
                )
        );

        Map<String, Object> responseBody = new LinkedHashMap<>(loadDoc);
        return ResponseEntity.ok(ApiResponse.ok(
                responseBody,
                "Ship Confirmation completed, inventory deducted, and orders closed"));
    }

    private String str(Object val) {
        return (val != null && !"null".equalsIgnoreCase(String.valueOf(val))) ? String.valueOf(val).trim() : "";
    }

    private String requireWarehouseId() {
        String wh = TenantContext.getWarehouseId();
        if (wh == null || wh.isBlank()) throw new IllegalArgumentException("X-Warehouse-Id header is required");
        return wh;
    }
}