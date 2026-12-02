package com.wms.inbound.workflow.service;

import com.wms.common.outbox.OutboxPublisher;
import com.wms.common.tenant.TenantContext;
import com.wms.inbound.workflow.dto.ReceiveGrnFromAsnRequest;
import com.wms.inbound.workflow.dto.ReceiveGrnFromAsnRequest.GrnLineReceipt;
import lombok.extern.slf4j.Slf4j;
import org.bson.Document;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.data.mongodb.core.query.Criteria;
import org.springframework.data.mongodb.core.query.Query;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.client.RestClient;

import java.time.Instant;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

@Slf4j
@Service
public class GrnLottablePropagationService {

    private static final String INBOUND_TOPIC = "wms.inbound.events";
    private static final String PUTAWAY_TOPIC = "wms.putaway.tasks";
    private static final String ASN_COLLECTION = "inbound_asns";
    private static final String GRN_COLLECTION = "inbound_grns";

    private final MongoTemplate mongoTemplate;
    private final OutboxPublisher outboxPublisher;
    private final RestClient inventoryClient;

    public GrnLottablePropagationService(
            MongoTemplate mongoTemplate,
            OutboxPublisher outboxPublisher,
            @Value("${wms.services.inventory-url:http://localhost:8085}") String inventoryUrl) {
        this.mongoTemplate = mongoTemplate;
        this.outboxPublisher = outboxPublisher;
        this.inventoryClient = RestClient.builder().baseUrl(inventoryUrl).build();
    }

    /**
     * Posts a Goods Receipt Note (GRN) against a VALIDATED ASN, propagates all 15 Lottable attributes
     * and Storer (ownerCustomerCode) into wms-inventory-service, and emits PUTAWAY_ELIGIBLE.
     */
    @Transactional
    public Map<String, Object> receiveGrnFromAsn(ReceiveGrnFromAsnRequest req) {
        String tenantId = TenantContext.getTenantId();
        String warehouseId = requireWarehouseId();

        String asnNo = req.getAsnNumber().trim().toUpperCase();
        Document asn = mongoTemplate.findOne(
                new Query(Criteria.where("tenantId").is(tenantId)
                        .and("warehouseId").is(warehouseId)
                        .and("asnNumber").is(asnNo)),
                Document.class,
                ASN_COLLECTION
        );

        if (asn == null) {
            throw new IllegalArgumentException("Inbound ASN not found: " + asnNo);
        }
        String asnStatus = str(asn.get("status")).toUpperCase();
        if (!"VALIDATED".equals(asnStatus) && !"PARTIALLY_RECEIVED".equals(asnStatus)) {
            throw new IllegalStateException("ASN " + asnNo + " must be VALIDATED before GRN receiving. Current: " + asnStatus);
        }

        String grnNo = (req.getGrnNumber() != null && !req.getGrnNumber().isBlank())
                ? req.getGrnNumber().trim().toUpperCase()
                : "GRN-" + UUID.randomUUID().toString().substring(0, 8).toUpperCase();

        String dockLoc = (req.getReceivingDockLocation() != null && !req.getReceivingDockLocation().isBlank())
                ? req.getReceivingDockLocation().trim().toUpperCase()
                : "DOCK-IN-01";
        String storer = str(asn.get("ownerCustomerCode"));
        String poNumber = str(asn.get("poNumber"));

        Map<String, GrnLineReceipt> overrideBySku = new HashMap<>();
        if (req.getLines() != null) {
            for (GrnLineReceipt line : req.getLines()) {
                overrideBySku.put(line.getSkuCode().trim().toUpperCase(), line);
            }
        }

        List<?> asnLines = asn.get("lines") instanceof List<?> list ? list : List.of();
        List<Document> grnLines = new ArrayList<>();
        boolean allAsnLinesFullyReceived = true;

        for (Object item : asnLines) {
            if (!(item instanceof Document asnLine)) continue;
            String sku = str(asnLine.get("skuCode"));
            double expectedQty = parseDouble(asnLine.get("expectedQty"), 0.0);
            double priorReceived = parseDouble(asnLine.get("receivedQty"), 0.0);
            double openAsnQty = Math.max(0.0, expectedQty - priorReceived);

            GrnLineReceipt rcvOverride = overrideBySku.get(sku.toUpperCase());
            if (!overrideBySku.isEmpty() && rcvOverride == null) {
                if (openAsnQty > 0.0) allAsnLinesFullyReceived = false;
                continue;
            }

            double goodQty = (rcvOverride != null && rcvOverride.getGoodQty() != null)
                    ? rcvOverride.getGoodQty()
                    : openAsnQty;
            double damagedQty = (rcvOverride != null && rcvOverride.getDamagedQty() != null)
                    ? rcvOverride.getDamagedQty()
                    : 0.0;

            if (goodQty <= 0.0 && damagedQty <= 0.0) continue;

            String lpn = (rcvOverride != null && rcvOverride.getLpn() != null && !rcvOverride.getLpn().isBlank())
                    ? rcvOverride.getLpn().trim().toUpperCase()
                    : "LPN-" + UUID.randomUUID().toString().substring(0, 8).toUpperCase();

            String uom = !str(asnLine.get("uom")).isBlank() ? str(asnLine.get("uom")) : "EACH";
            String disposition = (rcvOverride != null && rcvOverride.getDispositionStatus() != null)
                    ? rcvOverride.getDispositionStatus().trim().toUpperCase()
                    : "READY_FOR_PUTAWAY";

            // Merge ASN line 15 lottables with any GRN-time lottable overrides
            Map<String, Object> mergedLottables = new LinkedHashMap<>();
            if (asnLine.get("lottables") instanceof Map<?, ?> baseMap) {
                baseMap.forEach((k, v) -> mergedLottables.put(String.valueOf(k), v));
            }
            if (rcvOverride != null && rcvOverride.getLottableOverrides() != null) {
                rcvOverride.getLottableOverrides().toMap().forEach((k, v) -> {
                    if (v != null && !"null".equalsIgnoreCase(String.valueOf(v))) {
                        mergedLottables.put(k, v);
                    }
                });
            }

            String lotNumber = firstNonBlank(
                    str(mergedLottables.get("lottable01")),
                    str(asnLine.get("lotNumber")),
                    "NONE"
            );
            mergedLottables.putIfAbsent("lottable01", lotNumber);

            String expiryDate = firstNonBlank(
                    str(mergedLottables.get("lottable05")),
                    str(asnLine.get("expiryDate"))
            );

            // 1. Propagate receipt + 15 lottables + Storer synchronously to wms-inventory-service
            boolean syncedInventory = pushReceiptToInventoryService(
                    tenantId, warehouseId, grnNo, asnNo, storer, dockLoc,
                    lpn, sku, uom, lotNumber, expiryDate, goodQty, damagedQty,
                    disposition, req.getReceivedByOperatorId(), mergedLottables
            );

            // 2. Update ASN line received quantity
            double updatedReceived = priorReceived + goodQty + damagedQty;
            asnLine.put("receivedQty", updatedReceived);
            if (updatedReceived + 0.001 < expectedQty) {
                allAsnLinesFullyReceived = false;
            }

            Document grnLineDoc = new Document();
            grnLineDoc.put("skuCode", sku);
            grnLineDoc.put("uom", uom);
            grnLineDoc.put("lpn", lpn);
            grnLineDoc.put("locationCode", dockLoc);
            grnLineDoc.put("goodQty", goodQty);
            grnLineDoc.put("damagedQty", damagedQty);
            grnLineDoc.put("lotNumber", lotNumber);
            grnLineDoc.put("expiryDate", expiryDate);
            grnLineDoc.put("dispositionStatus", disposition);
            grnLineDoc.put("lottables", new Document(mergedLottables));
            grnLineDoc.put("inventorySyncedSync", syncedInventory);
            grnLines.add(grnLineDoc);

            // 3. Emit GRN_LINE_RECEIVED (for async Kafka fallback if synchronous REST was unavailable)
            Map<String, Object> grnEventPayload = new LinkedHashMap<>();
            grnEventPayload.put("tenantId", tenantId);
            grnEventPayload.put("warehouseId", warehouseId);
            grnEventPayload.put("grnNumber", grnNo);
            grnEventPayload.put("asnNumber", asnNo);
            grnEventPayload.put("poNumber", poNumber);
            grnEventPayload.put("ownerCustomerCode", storer);
            grnEventPayload.put("locationCode", dockLoc);
            grnEventPayload.put("lpn", lpn);
            grnEventPayload.put("skuCode", sku);
            grnEventPayload.put("uom", uom);
            grnEventPayload.put("lotNumber", lotNumber);
            grnEventPayload.put("expiryDate", expiryDate);
            grnEventPayload.put("goodQty", goodQty);
            grnEventPayload.put("damagedQty", damagedQty);
            grnEventPayload.put("dispositionStatus", disposition);
            grnEventPayload.put("performedBy", req.getReceivedByOperatorId());
            grnEventPayload.put("alreadySyncedToInventory", syncedInventory);
            grnEventPayload.put("lottables", mergedLottables);

            outboxPublisher.recordEvent(
                    tenantId,
                    "InboundGrn",
                    grnNo + ":" + lpn,
                    "GRN_LINE_RECEIVED",
                    INBOUND_TOPIC,
                    grnEventPayload
            );

            // 4. Emit PUTAWAY_ELIGIBLE so DirectedPutawayService + SuggestedLocationEngine assign target bin
            if (req.isTriggerPutawayEligibleEvent() && goodQty > 0.0 && "READY_FOR_PUTAWAY".equals(disposition)) {
                Map<String, Object> putawayPayload = new LinkedHashMap<>();
                putawayPayload.put("tenantId", tenantId);
                putawayPayload.put("warehouseId", warehouseId);
                putawayPayload.put("sourceDocumentType", "GRN");
                putawayPayload.put("sourceDocumentNumber", grnNo);
                putawayPayload.put("ownerCustomerCode", storer);
                putawayPayload.put("sourceLocationCode", dockLoc);
                putawayPayload.put("lpn", lpn);
                putawayPayload.put("skuCode", sku);
                putawayPayload.put("uom", uom);
                putawayPayload.put("quantity", goodQty);
                putawayPayload.put("lotNumber", lotNumber);
                putawayPayload.put("expiryDate", expiryDate);
                putawayPayload.put("itemType", rcvOverride != null && rcvOverride.getItemType() != null
                        ? rcvOverride.getItemType()
                        : firstNonBlank(str(mergedLottables.get("lottable10")), "AMBIENT"));
                if (rcvOverride != null && rcvOverride.getUnitWeightKg() != null) {
                    putawayPayload.put("unitWeightKg", rcvOverride.getUnitWeightKg());
                }
                if (rcvOverride != null && rcvOverride.getUnitVolumeCbm() != null) {
                    putawayPayload.put("unitVolumeCbm", rcvOverride.getUnitVolumeCbm());
                }
                putawayPayload.put("lottables", mergedLottables);

                outboxPublisher.recordEvent(
                        tenantId,
                        "InboundGrn",
                        grnNo + ":" + lpn,
                        "PUTAWAY_ELIGIBLE",
                        PUTAWAY_TOPIC,
                        putawayPayload
                );
            }
        }

        asn.put("status", allAsnLinesFullyReceived ? "RECEIVED" : "PARTIALLY_RECEIVED");
        asn.put("lastGrnNumber", grnNo);
        mongoTemplate.save(asn, ASN_COLLECTION);

        Document grnDoc = new Document();
        grnDoc.put("tenantId", tenantId);
        grnDoc.put("warehouseId", warehouseId);
        grnDoc.put("grnNumber", grnNo);
        grnDoc.put("asnNumber", asnNo);
        grnDoc.put("poNumber", poNumber);
        grnDoc.put("ownerCustomerCode", storer);
        grnDoc.put("receivingDockLocation", dockLoc);
        grnDoc.put("lines", grnLines);
        grnDoc.put("receivedBy", req.getReceivedByOperatorId());
        grnDoc.put("receivedAt", Instant.now());
        grnDoc.put("status", "POSTED");
        mongoTemplate.save(grnDoc, GRN_COLLECTION);

        return new LinkedHashMap<>(grnDoc);
    }

    public Map<String, Object> getAsnByNumber(String asnNumber) {
        String tenantId = TenantContext.getTenantId();
        String warehouseId = requireWarehouseId();
        Document asn = mongoTemplate.findOne(
                new Query(Criteria.where("tenantId").is(tenantId)
                        .and("warehouseId").is(warehouseId)
                        .and("asnNumber").is(asnNumber.trim().toUpperCase())),
                Document.class,
                ASN_COLLECTION
        );
        if (asn == null) {
            throw new IllegalArgumentException("Inbound ASN not found: " + asnNumber);
        }
        return new LinkedHashMap<>(asn);
    }

    private boolean pushReceiptToInventoryService(
            String tenantId, String warehouseId, String grnNo, String asnNo, String storer,
            String dockLoc, String lpn, String sku, String uom, String lotNumber, String expiryDate,
            double goodQty, double damagedQty, String disposition, String operatorId,
            Map<String, Object> lottables) {
        try {
            Map<String, Object> body = new LinkedHashMap<>();
            body.put("sourceDocType", "GRN");
            body.put("sourceDocNumber", grnNo);
            body.put("asnNumber", asnNo);
            body.put("ownerCustomerCode", storer);
            body.put("locationCode", dockLoc);
            body.put("lpn", lpn);
            body.put("skuCode", sku);
            body.put("uom", uom);
            body.put("lotNumber", lotNumber);
            if (!expiryDate.isBlank()) {
                body.put("expiryDate", expiryDate);
            }
            body.put("goodQty", goodQty);
            body.put("damagedQty", damagedQty);
            body.put("dispositionStatus", disposition);
            body.put("performedBy", operatorId);
            body.put("lottables", lottables);

            inventoryClient.post()
                    .uri("/api/v1/inventory/receipts/inbound")
                    .contentType(MediaType.APPLICATION_JSON)
                    .header("X-Tenant-Id", tenantId)
                    .header("X-Warehouse-Id", warehouseId)
                    .body(body)
                    .retrieve()
                    .body(Map.class);
            return true;
        } catch (Exception ex) {
            log.warn("Synchronous GRN inventory booking fallback for GRN={} LPN={} (will replay via Kafka): {}",
                    grnNo, lpn, ex.getMessage());
            return false;
        }
    }

    private String str(Object val) {
        return (val != null && !"null".equalsIgnoreCase(String.valueOf(val))) ? String.valueOf(val).trim() : "";
    }

    private String firstNonBlank(String... values) {
        for (String v : values) {
            if (v != null && !v.isBlank() && !"null".equalsIgnoreCase(v)) return v.trim();
        }
        return "";
    }

    private double parseDouble(Object val, double fallback) {
        if (val == null || "null".equalsIgnoreCase(String.valueOf(val))) return fallback;
        try { return Double.parseDouble(String.valueOf(val)); } catch (NumberFormatException ex) { return fallback; }
    }

    private String requireWarehouseId() {
        String wh = TenantContext.getWarehouseId();
        if (wh == null || wh.isBlank()) throw new IllegalArgumentException("X-Warehouse-Id header is required");
        return wh;
    }
}