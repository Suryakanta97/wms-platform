package com.wms.inbound.workflow.service;

import com.wms.common.outbox.OutboxPublisher;
import com.wms.common.tenant.TenantContext;
import com.wms.inbound.workflow.dto.ConvertPoToAsnRequest;
import com.wms.inbound.workflow.dto.ConvertPoToAsnRequest.AsnLineOverride;
import com.wms.inbound.workflow.dto.ValidateAsnRequest;
import com.wms.inbound.workflow.model.Lottable15Attributes;
import lombok.RequiredArgsConstructor;
import org.bson.Document;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.data.mongodb.core.query.Criteria;
import org.springframework.data.mongodb.core.query.Query;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

@Service
@RequiredArgsConstructor
public class PoToAsnWorkflowService {

    private static final String INBOUND_TOPIC = "wms.inbound.events";
    private static final String PO_COLLECTION = "purchase_orders";
    private static final String ASN_COLLECTION = "inbound_asns";

    private final MongoTemplate mongoTemplate;
    private final OutboxPublisher outboxPublisher;

    /**
     * Step 1A: Accepts an open Purchase Order so it becomes eligible for ASN conversion.
     */
    @Transactional
    public Map<String, Object> acceptPurchaseOrder(String poNumber, String approvedBy) {
        String tenantId = TenantContext.getTenantId();
        String warehouseId = requireWarehouseId();

        Document po = findPo(tenantId, warehouseId, poNumber);
        String currentStatus = str(po.get("status")).toUpperCase();
        if ("CANCELLED".equals(currentStatus) || "CLOSED".equals(currentStatus)) {
            throw new IllegalStateException("Cannot accept Purchase Order in status: " + currentStatus);
        }

        po.put("status", "ACCEPTED");
        po.put("acceptedBy", approvedBy != null && !approvedBy.isBlank() ? approvedBy : "INBOUND_SUPERVISOR");
        po.put("acceptedAt", Instant.now());
        mongoTemplate.save(po, PO_COLLECTION);

        outboxPublisher.recordEvent(
                tenantId,
                "PurchaseOrder",
                String.valueOf(po.get("_id")),
                "PO_ACCEPTED",
                INBOUND_TOPIC,
                Map.ofEntries(
                        Map.entry("tenantId", tenantId),
                        Map.entry("warehouseId", warehouseId),
                        Map.entry("poNumber", poNumber.trim().toUpperCase()),
                        Map.entry("status", "ACCEPTED")
                )
        );
        return new LinkedHashMap<>(po);
    }

    /**
     * Step 1B: Converts an ACCEPTED Purchase Order into an Inbound ASN with 15 Lottable attributes.
     */
    @Transactional
    public Map<String, Object> convertPoToAsn(String poNumber, ConvertPoToAsnRequest req) {
        String tenantId = TenantContext.getTenantId();
        String warehouseId = requireWarehouseId();

        Document po = findPo(tenantId, warehouseId, poNumber);
        String poStatus = str(po.get("status")).toUpperCase();
        if (!"ACCEPTED".equals(poStatus) && !"PARTIALLY_RECEIVED".equals(poStatus)) {
            throw new IllegalStateException("Purchase Order " + poNumber + " must be ACCEPTED before converting to ASN. Current: " + poStatus);
        }

        String asnNo = (req.getAsnNumber() != null && !req.getAsnNumber().isBlank())
                ? req.getAsnNumber().trim().toUpperCase()
                : "ASN-" + UUID.randomUUID().toString().substring(0, 8).toUpperCase();

        Map<String, AsnLineOverride> overrideBySku = new HashMap<>();
        if (req.getLineOverrides() != null) {
            for (AsnLineOverride ov : req.getLineOverrides()) {
                if (ov.getSkuCode() != null && !ov.getSkuCode().isBlank()) {
                    overrideBySku.put(ov.getSkuCode().trim().toUpperCase(), ov);
                }
            }
        }

        List<?> rawPoLines = po.get("lines") instanceof List<?> list ? list : List.of();
        if (rawPoLines.isEmpty()) {
            throw new IllegalStateException("Purchase Order " + poNumber + " has no line items to convert");
        }

        List<Document> asnLines = new ArrayList<>();
        int lineSeq = 1;
        for (Object item : rawPoLines) {
            if (!(item instanceof Map<?, ?> poLine)) continue;
            String sku = str(poLine.get("skuCode"));
            double orderedQty = parseDouble(poLine.get("orderedQty"), parseDouble(poLine.get("quantity"), 0.0));
            double receivedQty = parseDouble(poLine.get("receivedQty"), 0.0);
            double openQty = Math.max(0.0, orderedQty - receivedQty);

            AsnLineOverride ov = overrideBySku.get(sku.toUpperCase());
            double shipQty = (ov != null && ov.getShippedQty() != null && ov.getShippedQty() > 0.0)
                    ? ov.getShippedQty()
                    : openQty;

            if (shipQty <= 0.0) continue;

            Map<String, Object> lottableMap = (ov != null && ov.getLottables() != null)
                    ? ov.getLottables().toMap()
                    : defaultLottables(asnNo, lineSeq);

            Document asnLine = new Document();
            asnLine.put("lineNumber", lineSeq++);
            asnLine.put("poLineNumber", poLine.get("lineNumber") != null ? poLine.get("lineNumber") : lineSeq - 1);
            asnLine.put("skuCode", sku);
            asnLine.put("skuDescription", str(poLine.get("skuDescription")));
            asnLine.put("uom", !str(poLine.get("uom")).isBlank() ? str(poLine.get("uom")) : "EACH");
            asnLine.put("expectedQty", shipQty);
            asnLine.put("receivedQty", 0.0);
            asnLine.put("lotNumber", lottableMap.get("lottable01"));
            asnLine.put("expiryDate", lottableMap.get("lottable05"));
            asnLine.put("lottables", new Document(lottableMap));
            asnLines.add(asnLine);
        }

        Instant now = Instant.now();
        Document asn = new Document();
        asn.put("tenantId", tenantId);
        asn.put("warehouseId", warehouseId);
        asn.put("asnNumber", asnNo);
        asn.put("poNumber", str(po.get("poNumber")));
        asn.put("supplierCode", str(po.get("supplierCode")));
        asn.put("supplierName", str(po.get("supplierName")));
        asn.put("ownerCustomerCode", str(po.get("ownerCustomerCode")));
        asn.put("carrierCode", req.getCarrierCode());
        asn.put("trailerNumber", req.getTrailerNumber());
        asn.put("dockDoorCode", req.getDockDoorCode());
        asn.put("expectedArrivalAt", req.getExpectedArrivalAt() != null ? req.getExpectedArrivalAt() : now.plusSeconds(3600));
        asn.put("lines", asnLines);
        asn.put("status", "CREATED");
        asn.put("createdBy", req.getOperatorId());
        asn.put("createdAt", now);

        mongoTemplate.save(asn, ASN_COLLECTION);

        po.put("status", "ASN_CREATED");
        po.put("linkedAsnNumber", asnNo);
        mongoTemplate.save(po, PO_COLLECTION);

        outboxPublisher.recordEvent(
                tenantId,
                "InboundAsn",
                String.valueOf(asn.get("_id")),
                "ASN_CREATED_FROM_PO",
                INBOUND_TOPIC,
                Map.ofEntries(
                        Map.entry("tenantId", tenantId),
                        Map.entry("warehouseId", warehouseId),
                        Map.entry("asnNumber", asnNo),
                        Map.entry("poNumber", str(po.get("poNumber"))),
                        Map.entry("ownerCustomerCode", str(po.get("ownerCustomerCode")))
                )
        );

        if (req.isAutoValidateAfterConversion()) {
            ValidateAsnRequest valReq = new ValidateAsnRequest();
            valReq.setValidatedByOperatorId(req.getOperatorId());
            return validateAsn(asnNo, valReq);
        }
        return new LinkedHashMap<>(asn);
    }

    /**
     * Step 1C: Validates an Inbound ASN against PO tolerances and Storer/SKU 15-Lottable rules.
     */
    @Transactional
    public Map<String, Object> validateAsn(String asnNumber, ValidateAsnRequest req) {
        String tenantId = TenantContext.getTenantId();
        String warehouseId = requireWarehouseId();

        Document asn = findAsn(tenantId, warehouseId, asnNumber);
        List<String> errors = new ArrayList<>();
        LocalDate today = LocalDate.now(ZoneOffset.UTC);

        String poNo = str(asn.get("poNumber"));
        Map<String, Double> poOpenQtyBySku = new HashMap<>();
        if (!poNo.isBlank()) {
            Document po = findPo(tenantId, warehouseId, poNo);
            String poStatus = str(po.get("status")).toUpperCase();
            if ("CANCELLED".equals(poStatus) || "DRAFT".equals(poStatus)) {
                errors.add("Linked PO " + poNo + " is in invalid status: " + poStatus);
            }
            if (po.get("lines") instanceof List<?> poLines) {
                for (Object obj : poLines) {
                    if (obj instanceof Map<?, ?> m) {
                        double ord = parseDouble(m.get("orderedQty"), parseDouble(m.get("quantity"), 0.0));
                        double rec = parseDouble(m.get("receivedQty"), 0.0);
                        poOpenQtyBySku.merge(str(m.get("skuCode")).toUpperCase(), Math.max(0.0, ord - rec), Double::sum);
                    }
                }
            }
        }

        double tolPct = req.getOverDeliveryTolerancePct() != null ? req.getOverDeliveryTolerancePct() : 5.0;
        int minShelfDays = req.getMinRemainingShelfLifeDays() != null ? req.getMinRemainingShelfLifeDays() : 0;
        List<String> mandatoryLottables = req.getMandatoryLottableKeys() != null
                ? req.getMandatoryLottableKeys()
                : List.of("lottable01");

        if (asn.get("lines") instanceof List<?> asnLines) {
            for (Object obj : asnLines) {
                if (!(obj instanceof Map<?, ?> line)) continue;
                String sku = str(line.get("skuCode"));
                double expQty = parseDouble(line.get("expectedQty"), 0.0);

                // 1. Validate PO over-delivery tolerance
                if (poOpenQtyBySku.containsKey(sku.toUpperCase())) {
                    double maxAllowed = poOpenQtyBySku.get(sku.toUpperCase()) * (1.0 + (tolPct / 100.0));
                    if (expQty > maxAllowed + 0.001) {
                        errors.add(String.format("SKU %s ASN qty %.2f exceeds PO tolerance max %.2f", sku, expQty, maxAllowed));
                    }
                }

                // 2. Validate 15 Lottable Rules
                Map<?, ?> lottables = line.get("lottables") instanceof Map<?, ?> m ? m : Map.of();
                for (String reqKey : mandatoryLottables) {
                    Object val = lottables.get(reqKey);
                    if (val == null || String.valueOf(val).isBlank() || "null".equalsIgnoreCase(String.valueOf(val))) {
                        errors.add(String.format("SKU %s missing mandatory storer attribute '%s'", sku, reqKey));
                    }
                }

                // 3. Validate Lottable05 (Expiry Date) minimum remaining shelf life
                Object expObj = lottables.get("lottable05");
                if (expObj != null && !"null".equalsIgnoreCase(String.valueOf(expObj)) && !String.valueOf(expObj).isBlank()) {
                    try {
                        LocalDate expDate = LocalDate.parse(String.valueOf(expObj));
                        long remainingDays = ChronoUnit.DAYS.between(today, expDate);
                        if (remainingDays < minShelfDays) {
                            errors.add(String.format("SKU %s expiry %s has %d days remaining (min required: %d)",
                                    sku, expDate, remainingDays, minShelfDays));
                        }
                    } catch (Exception ignored) {
                    }
                }
            }
        }

        boolean valid = errors.isEmpty();
        asn.put("status", valid ? "VALIDATED" : "VALIDATION_FAILED");
        asn.put("validationErrors", errors);
        asn.put("validatedBy", req.getValidatedByOperatorId());
        asn.put("validatedAt", Instant.now());
        mongoTemplate.save(asn, ASN_COLLECTION);

        outboxPublisher.recordEvent(
                tenantId,
                "InboundAsn",
                String.valueOf(asn.get("_id")),
                valid ? "ASN_VALIDATED" : "ASN_VALIDATION_FAILED",
                INBOUND_TOPIC,
                Map.ofEntries(
                        Map.entry("tenantId", tenantId),
                        Map.entry("warehouseId", warehouseId),
                        Map.entry("asnNumber", asnNumber.trim().toUpperCase()),
                        Map.entry("status", asn.get("status")),
                        Map.entry("errorCount", errors.size())
                )
        );

        return new LinkedHashMap<>(asn);
    }

    private Map<String, Object> defaultLottables(String asnNo, int lineSeq) {
        LocalDate today = LocalDate.now(ZoneOffset.UTC);
        return Lottable15Attributes.builder()
                .lottable01("LOT-" + asnNo + "-L" + lineSeq)
                .lottable02("MILL-" + lineSeq)
                .lottable03("IN")
                .lottable04(today.minusDays(5))
                .lottable05(today.plusDays(365))
                .lottable06(today.plusDays(300))
                .lottable07("GRADE_A")
                .lottable09("CLEARED")
                .lottable10("AMBIENT")
                .build()
                .toMap();
    }

    private Document findPo(String tenantId, String warehouseId, String poNumber) {
        Document po = mongoTemplate.findOne(
                new Query(Criteria.where("tenantId").is(tenantId)
                        .and("warehouseId").is(warehouseId)
                        .and("poNumber").is(poNumber.trim().toUpperCase())),
                Document.class,
                PO_COLLECTION
        );
        if (po == null) {
            throw new IllegalArgumentException("Purchase Order not found: " + poNumber);
        }
        return po;
    }

    private Document findAsn(String tenantId, String warehouseId, String asnNumber) {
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
        return asn;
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