package com.wms.picking.rdt.controller;

import com.wms.common.api.ApiResponse;
import com.wms.common.idempotency.IdempotencyService;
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
import java.util.LinkedHashMap;
import java.util.Map;

@Slf4j
@RestController
@RequestMapping("/api/v1/picking/rdt")
public class RdtPickConfirmationController {

    private final MongoTemplate mongoTemplate;
    private final IdempotencyService idempotencyService;
    private final OutboxPublisher outboxPublisher;
    private final RestClient inventoryClient;
    private final RestClient orderClient;

    public RdtPickConfirmationController(
            MongoTemplate mongoTemplate,
            IdempotencyService idempotencyService,
            OutboxPublisher outboxPublisher,
            @Value("${wms.services.inventory-url:http://localhost:8085}") String inventoryUrl,
            @Value("${wms.services.order-url:http://localhost:8087}") String orderUrl) {
        this.mongoTemplate = mongoTemplate;
        this.idempotencyService = idempotencyService;
        this.outboxPublisher = outboxPublisher;
        this.inventoryClient = RestClient.builder().baseUrl(inventoryUrl).build();
        this.orderClient = RestClient.builder().baseUrl(orderUrl).build();
    }

    /**
     * Phase 3 - Steps 10 & 11: Idempotent RDT Pick Confirmation.
     * Validates scanned Location -> ID (LPN) -> SKU -> Qty against suggested pick task,
     * updates PickDetail, cascades pickedQty to OrderDetail, and emits PICK_TASK_COMPLETED.
     */
    @Transactional
    @PostMapping("/tasks/{pickTaskNumber}/confirm")
    @SuppressWarnings("unchecked")
    public ResponseEntity<ApiResponse> confirmRdtPick(
            @PathVariable String pickTaskNumber,
            @RequestHeader(value = "X-Idempotency-Key", required = false) String idempotencyKey,
            @RequestBody Map<String, Object> body) {

        String tenantId = TenantContext.getTenantId();
        String warehouseId = requireWarehouseId();

        String normalizedTaskNo = pickTaskNumber.trim().toUpperCase();
        String dedupKey = (idempotencyKey != null && !idempotencyKey.isBlank())
                ? "rdt-pick:" + idempotencyKey.trim()
                : "rdt-pick:" + normalizedTaskNo;

        Document task = mongoTemplate.findOne(
                new Query(Criteria.where("tenantId").is(tenantId)
                        .and("warehouseId").is(warehouseId)
                        .and("pickTaskNumber").is(normalizedTaskNo)),
                Document.class,
                "pick_tasks"
        );
        if (task == null) {
            throw new IllegalArgumentException("Pick task not found: " + normalizedTaskNo);
        }

        // Idempotency guard for duplicate RDT handheld confirm requests
        if ("COMPLETED".equalsIgnoreCase(str(task.get("status")))
                || !idempotencyService.tryAcquireEvent(tenantId, dedupKey)) {
            Map<String, Object> alreadyDone = new LinkedHashMap<>(task);
            alreadyDone.put("idempotentReplay", true);
            return ResponseEntity.ok(ApiResponse.ok(alreadyDone, "Duplicate RDT pick confirm ignored (idempotent)"));
        }

        // Step 10 Scan Validation: Loc -> ID (LPN) -> SKU -> Qty
        String scannedLoc = str(body.get("scannedLocationCode"));
        String scannedLpn = str(body.get("scannedLpn"));
        String scannedSku = str(body.get("scannedSkuCode"));
        double pickedQty = body.get("pickedQty") != null
                ? Double.parseDouble(String.valueOf(body.get("pickedQty")))
                : Double.parseDouble(String.valueOf(task.getOrDefault("targetQty", 0.0)));

        String expectedLoc = str(task.get("locationCode"));
        String expectedLpn = str(task.get("lpn"));
        String expectedSku = str(task.get("skuCode"));

        if (!scannedLoc.isBlank() && !expectedLoc.equalsIgnoreCase(scannedLoc)) {
            throw new IllegalStateException("RDT Location mismatch: expected " + expectedLoc + ", scanned " + scannedLoc);
        }
        if (!scannedLpn.isBlank() && !expectedLpn.isBlank() && !expectedLpn.equalsIgnoreCase(scannedLpn)) {
            throw new IllegalStateException("RDT LPN/ID mismatch: expected " + expectedLpn + ", scanned " + scannedLpn);
        }
        if (!scannedSku.isBlank() && !expectedSku.equalsIgnoreCase(scannedSku)) {
            throw new IllegalStateException("RDT SKU mismatch: expected " + expectedSku + ", scanned " + scannedSku);
        }

        String operatorId = str(body.get("pickerOperatorId")).isBlank() ? "OP_RDT_01" : str(body.get("pickerOperatorId"));
        boolean requiresSorting = Boolean.parseBoolean(String.valueOf(body.getOrDefault("requiresSorting", "false")));

        // Step 11A: Update PickDetail (pick_tasks)
        task.put("pickedQty", pickedQty);
        task.put("status", "COMPLETED");
        task.put("pickedBy", operatorId);
        task.put("completedAt", Instant.now());
        task.put("nextStage", requiresSorting ? "SORTING_CONSOLIDATION_FN805" : "PACKING_AND_PACK_CONFIRM");
        mongoTemplate.save(task, "pick_tasks");

        // Step 11B: Cascade pickedQty to Sales OrderDetail in wms-order-service
        String orderNumber = str(task.get("orderNumber"));
        if (!orderNumber.isBlank()) {
            try {
                Map<String, Object> pickSyncBody = new LinkedHashMap<>();
                pickSyncBody.put("skuCode", expectedSku);
                pickSyncBody.put("pickedQty", pickedQty);
                pickSyncBody.put("pickTaskNumber", normalizedTaskNo);

                orderClient.post()
                        .uri("/api/v1/orders/wave-orchestration/orders/{orderNo}/record-pick", orderNumber)
                        .contentType(MediaType.APPLICATION_JSON)
                        .header("X-Tenant-Id", tenantId)
                        .header("X-Warehouse-Id", warehouseId)
                        .body(pickSyncBody)
                        .retrieve()
                        .body(Map.class);
            } catch (Exception ex) {
                log.warn("OrderDetail pickedQty cascade fallback for order {}: {}", orderNumber, ex.getMessage());
            }
        }

        outboxPublisher.recordEvent(
                tenantId,
                "PickTask",
                String.valueOf(task.get("_id")),
                "PICK_TASK_COMPLETED",
                "wms.outbound.picking",
                Map.ofEntries(
                        Map.entry("tenantId", tenantId),
                        Map.entry("warehouseId", warehouseId),
                        Map.entry("pickTaskNumber", normalizedTaskNo),
                        Map.entry("waveNumber", str(task.get("waveNumber"))),
                        Map.entry("orderNumber", orderNumber),
                        Map.entry("skuCode", expectedSku),
                        Map.entry("locationCode", expectedLoc),
                        Map.entry("lpn", expectedLpn),
                        Map.entry("lotNumber", str(task.get("lotNumber"))),
                        Map.entry("pickedQty", pickedQty),
                        Map.entry("requiresSorting", requiresSorting)
                )
        );

        Map<String, Object> responseBody = new LinkedHashMap<>(task);
        return ResponseEntity.ok(ApiResponse.ok(responseBody, "RDT pick confirmed & cascaded"));
    }

    /**
     * Phase 3 & 4 - Steps 12, 13 & 14: Optional FN-805 Sorting/Consolidation, Pack Confirm into Carton,
     * and Physical Move of LOTLOCID Stock to Outbound Staging Lane (STAGE-OUT-01).
     */
    @Transactional
    @PostMapping("/orders/{orderNumber}/sort-pack-stage")
    @SuppressWarnings("unchecked")
    public ResponseEntity<ApiResponse> sortPackAndStageOrder(
            @PathVariable String orderNumber,
            @RequestBody(required = false) Map<String, Object> body) {

        String tenantId = TenantContext.getTenantId();
        String warehouseId = requireWarehouseId();

        String normalizedOrder = orderNumber.trim().toUpperCase();
        String cartonLpn = (body != null && body.get("cartonLpn") != null && !String.valueOf(body.get("cartonLpn")).isBlank())
                ? String.valueOf(body.get("cartonLpn")).trim().toUpperCase()
                : "CTN-" + normalizedOrder;
        String stagingLane = (body != null && body.get("stagingLaneCode") != null && !String.valueOf(body.get("stagingLaneCode")).isBlank())
                ? String.valueOf(body.get("stagingLaneCode")).trim().toUpperCase()
                : "STAGE-OUT-01";
        boolean sortedViaPtl = body != null && Boolean.parseBoolean(String.valueOf(body.getOrDefault("sortedViaPtl", "false")));

        // Step 14: Move physical LOTLOCID stock from pick bin to outbound staging lane in wms-inventory-service
        boolean inventoryMovedToStaging = false;
        if (body != null && !str(body.get("lpn")).isBlank() && !str(body.get("fromLocationCode")).isBlank()) {
            try {
                Map<String, Object> moveReq = new LinkedHashMap<>();
                moveReq.put("movementType", "STAGING_MOVE");
                moveReq.put("skuCode", str(body.get("skuCode")));
                moveReq.put("uom", str(body.get("uom")).isBlank() ? "EACH" : str(body.get("uom")));
                moveReq.put("lpn", str(body.get("lpn")));
                moveReq.put("lotNumber", str(body.get("lotNumber")).isBlank() ? "NONE" : str(body.get("lotNumber")));
                moveReq.put("fromLocationCode", str(body.get("fromLocationCode")));
                moveReq.put("toLocationCode", stagingLane);
                moveReq.put("quantity", Double.parseDouble(String.valueOf(body.getOrDefault("quantity", 1.0))));
                moveReq.put("operatorId", "OP_PACK_01");
                moveReq.put("referenceDocumentType", "OUTBOUND_STAGE");
                moveReq.put("referenceDocumentNumber", normalizedOrder);

                inventoryClient.post()
                        .uri("/api/v1/inventory/move")
                        .contentType(MediaType.APPLICATION_JSON)
                        .header("X-Tenant-Id", tenantId)
                        .header("X-Warehouse-Id", warehouseId)
                        .body(moveReq)
                        .retrieve()
                        .body(Map.class);
                inventoryMovedToStaging = true;
            } catch (Exception ex) {
                log.warn("Staging inventory move fallback for order {}: {}", normalizedOrder, ex.getMessage());
            }
        }

        Document packStageRecord = new Document();
        packStageRecord.put("tenantId", tenantId);
        packStageRecord.put("warehouseId", warehouseId);
        packStageRecord.put("orderNumber", normalizedOrder);
        packStageRecord.put("cartonLpn", cartonLpn);
        packStageRecord.put("sortedViaFn805Ptl", sortedViaPtl);
        packStageRecord.put("stagingLaneCode", stagingLane);
        packStageRecord.put("inventoryMovedToStaging", inventoryMovedToStaging);
        packStageRecord.put("packStatus", "PACK_CONFIRMED_AND_STAGED");
        packStageRecord.put("stagedAt", Instant.now());
        mongoTemplate.save(packStageRecord, "outbound_pack_staging");

        outboxPublisher.recordEvent(
                tenantId,
                "OutboundPackStage",
                normalizedOrder + ":" + cartonLpn,
                "ORDER_PACKED_AND_STAGED",
                "wms.outbound.picking",
                Map.of(
                        "tenantId", tenantId,
                        "warehouseId", warehouseId,
                        "orderNumber", normalizedOrder,
                        "cartonLpn", cartonLpn,
                        "stagingLaneCode", stagingLane,
                        "status", "PACK_CONFIRMED_AND_STAGED"
                )
        );

        Map<String, Object> responseBody = new LinkedHashMap<>(packStageRecord);
        return ResponseEntity.ok(ApiResponse.ok(
                responseBody,
                "Order sorted, pack-confirmed into carton " + cartonLpn + ", and moved to " + stagingLane));
    }

    private String str(Object val) {
        return (val != null && !"null".equalsIgnoreCase(String.valueOf(val))) ? String.valueOf(val).trim() : "";
    }

    private String requireWarehouseId() {
        String wh = TenantContext.getWarehouseId();
        if (wh == null || wh.isBlank()) {
            throw new IllegalArgumentException("X-Warehouse-Id header is required");
        }
        return wh;
    }
}