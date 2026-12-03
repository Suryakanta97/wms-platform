package com.wms.inbound.workflow.service;

import com.wms.common.outbox.OutboxPublisher;
import com.wms.common.tenant.TenantContext;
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
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

@Slf4j
@Service
public class InboundReceiptLifecycleService {

    private static final String ASN_COLLECTION = "inbound_asns";
    private static final String RECEIPT_COLLECTION = "inbound_receipts";
    private static final String RECEIPT_DETAIL_COLLECTION = "inbound_receipt_details";
    private static final String INBOUND_TOPIC = "wms.inbound.events";
    private static final String PUTAWAY_TOPIC = "wms.putaway.tasks";

    private final MongoTemplate mongoTemplate;
    private final OutboxPublisher outboxPublisher;
    private final RestClient inventoryClient;

    public InboundReceiptLifecycleService(
            MongoTemplate mongoTemplate,
            OutboxPublisher outboxPublisher,
            @Value("${wms.services.inventory-url:http://localhost:8085}") String inventoryUrl) {
        this.mongoTemplate = mongoTemplate;
        this.outboxPublisher = outboxPublisher;
        this.inventoryClient = RestClient.builder().baseUrl(inventoryUrl).build();
    }

    /**
     * Step 1: Creates an editable Receipt Header + Receipt Detail rows from a VALIDATED ASN (Ack for receiving).
     */
    @Transactional
    public Map<String, Object> createReceiptFromAsn(String asnNumber, String dockLocation, String operatorId) {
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
            throw new IllegalArgumentException("ASN not found: " + asnNumber);
        }
        String asnStatus = str(asn.get("status")).toUpperCase();
        if (!"VALIDATED".equals(asnStatus) && !"PARTIALLY_RECEIVED".equals(asnStatus)) {
            throw new IllegalStateException("ASN " + asnNumber + " must be VALIDATED before creating Receipt. Current: " + asnStatus);
        }

        String receiptNo = "RCP-" + UUID.randomUUID().toString().substring(0, 8).toUpperCase();
        String effectiveDock = (dockLocation != null && !dockLocation.isBlank()) ? dockLocation.trim().toUpperCase() : "DOCK-IN-01";
        String storer = str(asn.get("ownerCustomerCode"));

        Document receiptHeader = new Document();
        receiptHeader.put("tenantId", tenantId);
        receiptHeader.put("warehouseId", warehouseId);
        receiptHeader.put("receiptNumber", receiptNo);
        receiptHeader.put("asnNumber", asnNumber.trim().toUpperCase());
        receiptHeader.put("poNumber", str(asn.get("poNumber")));
        receiptHeader.put("ownerCustomerCode", storer);
        receiptHeader.put("dockLocationCode", effectiveDock);
        receiptHeader.put("status", "OPEN_FOR_RECEIVING");
        receiptHeader.put("createdBy", operatorId != null ? operatorId : "OP_RCV_01");
        receiptHeader.put("createdAt", Instant.now());
        mongoTemplate.save(receiptHeader, RECEIPT_COLLECTION);

        List<Document> details = new ArrayList<>();
        int lineNo = 1;
        if (asn.get("lines") instanceof List<?> rawLines) {
            for (Object obj : rawLines) {
                if (!(obj instanceof Map<?, ?> line)) continue;
                double expected = parseDouble(line.get("expectedQty"), 0.0);
                double priorRcv = parseDouble(line.get("receivedQty"), 0.0);
                double openQty = Math.max(0.0, expected - priorRcv);
                if (openQty <= 0.0) continue;

                Map<String, Object> lottables = new LinkedHashMap<>();
                if (line.get("lottables") instanceof Map<?, ?> lm) {
                    lm.forEach((k, v) -> lottables.put(String.valueOf(k), v));
                }
                String lot = !str(lottables.get("lottable01")).isBlank()
                        ? str(lottables.get("lottable01"))
                        : (!str(line.get("lotNumber")).isBlank() ? str(line.get("lotNumber")) : "LOT-" + receiptNo + "-" + lineNo);
                lottables.putIfAbsent("lottable01", lot);

                Document detail = new Document();
                detail.put("tenantId", tenantId);
                detail.put("warehouseId", warehouseId);
                detail.put("receiptNumber", receiptNo);
                detail.put("lineNumber", lineNo++);
                detail.put("skuCode", str(line.get("skuCode")));
                detail.put("uom", !str(line.get("uom")).isBlank() ? str(line.get("uom")) : "EACH");
                detail.put("expectedQty", expected);
                detail.put("receivedGoodQty", openQty); // Editable before Finalize
                detail.put("receivedDamagedQty", 0.0);
                detail.put("lpn", "LPN-" + UUID.randomUUID().toString().substring(0, 8).toUpperCase());
                detail.put("locationCode", effectiveDock);
                detail.put("lotNumber", lot);
                detail.put("expiryDate", str(lottables.get("lottable05")));
                detail.put("dispositionStatus", "READY_FOR_PUTAWAY");
                detail.put("lottables", new Document(lottables));
                detail.put("lineStatus", "ACKNOWLEDGED");
                mongoTemplate.save(detail, RECEIPT_DETAIL_COLLECTION);
                details.add(detail);
            }
        }

        Map<String, Object> response = new LinkedHashMap<>(receiptHeader);
        response.put("details", details);
        return response;
    }

    /**
     * Step 2: Allows warehouse receiver to edit receivedGoodQty, receivedDamagedQty, LPN, or lottables before Finalize.
     */
    @Transactional
    public Map<String, Object> editReceiptDetailLine(
            String receiptNumber,
            int lineNumber,
            Double newGoodQty,
            Double newDamagedQty,
            String newLpn,
            String dispositionStatus) {
        String tenantId = TenantContext.getTenantId();
        String warehouseId = requireWarehouseId();

        Document header = findReceiptHeader(tenantId, warehouseId, receiptNumber);
        if ("COMPLETED".equalsIgnoreCase(str(header.get("status")))) {
            throw new IllegalStateException("Cannot edit Receipt " + receiptNumber + " after it has been FINALIZED");
        }

        Document detail = mongoTemplate.findOne(
                new Query(Criteria.where("tenantId").is(tenantId)
                        .and("warehouseId").is(warehouseId)
                        .and("receiptNumber").is(receiptNumber.trim().toUpperCase())
                        .and("lineNumber").is(lineNumber)),
                Document.class,
                RECEIPT_DETAIL_COLLECTION
        );
        if (detail == null) {
            throw new IllegalArgumentException("Receipt detail line " + lineNumber + " not found on " + receiptNumber);
        }

        if (newGoodQty != null && newGoodQty >= 0.0) {
            detail.put("receivedGoodQty", newGoodQty);
        }
        if (newDamagedQty != null && newDamagedQty >= 0.0) {
            detail.put("receivedDamagedQty", newDamagedQty);
        }
        if (newLpn != null && !newLpn.isBlank()) {
            detail.put("lpn", newLpn.trim().toUpperCase());
        }
        if (dispositionStatus != null && !dispositionStatus.isBlank()) {
            detail.put("dispositionStatus", dispositionStatus.trim().toUpperCase());
        }
        detail.put("updatedAt", Instant.now());
        mongoTemplate.save(detail, RECEIPT_DETAIL_COLLECTION);

        return new LinkedHashMap<>(detail);
    }

    /**
     * Step 3: Finalizes Receipt (Storer-based), writes to LOTLOCID inventory table, marks Receipt COMPLETED,
     * and emits PUTAWAY_ELIGIBLE so Suggested Location Engine assigns storage bins.
     */
    @Transactional
    public Map<String, Object> finalizeReceiptToInventory(String receiptNumber, String finalizedBy) {
        String tenantId = TenantContext.getTenantId();
        String warehouseId = requireWarehouseId();

        Document header = findReceiptHeader(tenantId, warehouseId, receiptNumber);
        if ("COMPLETED".equalsIgnoreCase(str(header.get("status")))) {
            return new LinkedHashMap<>(header);
        }

        List<Document> details = mongoTemplate.find(
                new Query(Criteria.where("tenantId").is(tenantId)
                        .and("warehouseId").is(warehouseId)
                        .and("receiptNumber").is(receiptNumber.trim().toUpperCase())),
                Document.class,
                RECEIPT_DETAIL_COLLECTION
        );
        if (details.isEmpty()) {
            throw new IllegalStateException("Receipt " + receiptNumber + " has no detail lines to finalize");
        }

        String storer = str(header.get("ownerCustomerCode"));
        List<String> createdLotLocIds = new ArrayList<>();

        for (Document line : details) {
            double goodQty = parseDouble(line.get("receivedGoodQty"), 0.0);
            double damagedQty = parseDouble(line.get("receivedDamagedQty"), 0.0);
            if (goodQty <= 0.0 && damagedQty <= 0.0) continue;

            String sku = str(line.get("skuCode"));
            String uom = str(line.get("uom"));
            String loc = str(line.get("locationCode"));
            String lpn = str(line.get("lpn"));
            String lot = str(line.get("lotNumber"));
            String expiry = str(line.get("expiryDate"));
            String disposition = str(line.get("dispositionStatus"));

            Map<String, Object> lottables = new LinkedHashMap<>();
            if (line.get("lottables") instanceof Map<?, ?> lm) {
                lm.forEach((k, v) -> lottables.put(String.valueOf(k), v));
            }

            Map<String, Object> invPayload = new LinkedHashMap<>();
            invPayload.put("sourceDocType", "RECEIPT");
            invPayload.put("sourceDocNumber", receiptNumber.trim().toUpperCase());
            invPayload.put("ownerCustomerCode", storer);
            invPayload.put("locationCode", loc);
            invPayload.put("lpn", lpn);
            invPayload.put("skuCode", sku);
            invPayload.put("uom", uom);
            invPayload.put("lotNumber", lot);
            if (!expiry.isBlank()) invPayload.put("expiryDate", expiry);
            invPayload.put("goodQty", goodQty);
            invPayload.put("damagedQty", damagedQty);
            invPayload.put("dispositionStatus", disposition);
            invPayload.put("performedBy", finalizedBy != null ? finalizedBy : "OP_RCV_SUP");
            invPayload.put("lottables", lottables);

            inventoryClient.post()
                    .uri("/api/v1/inventory/receipts/inbound")
                    .contentType(MediaType.APPLICATION_JSON)
                    .header("X-Tenant-Id", tenantId)
                    .header("X-Warehouse-Id", warehouseId)
                    .body(invPayload)
                    .retrieve()
                    .body(Map.class);

            String lotLocId = lot + "|" + loc + "|" + lpn;
            createdLotLocIds.add(lotLocId);

            line.put("lotxlocxid", lotLocId);
            line.put("lineStatus", "POSTED_TO_LOTLOCID");
            mongoTemplate.save(line, RECEIPT_DETAIL_COLLECTION);

            if (goodQty > 0.0 && "READY_FOR_PUTAWAY".equalsIgnoreCase(disposition)) {
                outboxPublisher.recordEvent(
                        tenantId,
                        "InboundReceiptDetail",
                        receiptNumber + ":" + lpn,
                        "PUTAWAY_ELIGIBLE",
                        PUTAWAY_TOPIC,
                        Map.of(
                                "tenantId", tenantId,
                                "warehouseId", warehouseId,
                                "sourceDocumentType", "RECEIPT",
                                "sourceDocumentNumber", receiptNumber.trim().toUpperCase(),
                                "ownerCustomerCode", storer,
                                "sourceLocationCode", loc,
                                "lpn", lpn,
                                "skuCode", sku,
                                "uom", uom,
                                "quantity", goodQty,
                                "lotNumber", lot,
                                "lotxlocxid", lotLocId
                        )
                );
            }
        }

        header.put("status", "COMPLETED");
        header.put("finalizedBy", finalizedBy != null ? finalizedBy : "OP_RCV_SUP");
        header.put("finalizedAt", Instant.now());
        header.put("lotxlocxidsCreated", createdLotLocIds);
        mongoTemplate.save(header, RECEIPT_COLLECTION);

        outboxPublisher.recordEvent(
                tenantId,
                "InboundReceipt",
                String.valueOf(header.get("_id")),
                "RECEIPT_FINALIZED",
                INBOUND_TOPIC,
                Map.of(
                        "tenantId", tenantId,
                        "warehouseId", warehouseId,
                        "receiptNumber", receiptNumber.trim().toUpperCase(),
                        "ownerCustomerCode", storer,
                        "lotxlocxidsCreated", createdLotLocIds
                )
        );

        Map<String, Object> result = new LinkedHashMap<>(header);
        result.put("details", details);
        return result;
    }

    private Document findReceiptHeader(String tenantId, String warehouseId, String receiptNumber) {
        Document header = mongoTemplate.findOne(
                new Query(Criteria.where("tenantId").is(tenantId)
                        .and("warehouseId").is(warehouseId)
                        .and("receiptNumber").is(receiptNumber.trim().toUpperCase())),
                Document.class,
                RECEIPT_COLLECTION
        );
        if (header == null) {
            throw new IllegalArgumentException("Receipt not found: " + receiptNumber);
        }
        return header;
    }

    private String str(Object val) {
        return (val != null && !"null".equalsIgnoreCase(String.valueOf(val))) ? String.valueOf(val).trim() : "";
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