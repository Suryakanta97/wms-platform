package com.wms.order.orchestration.service;

import com.wms.common.outbox.OutboxPublisher;
import com.wms.common.tenant.TenantContext;
import com.wms.order.orchestration.model.StorerWaveAllocationPolicy;
import com.wms.order.orchestration.model.WaveBuildExecutionRecord;
import com.wms.order.orchestration.model.WaveBuildExecutionRecord.AllocatedWaveLine;
import com.wms.order.orchestration.repository.StorerWaveAllocationPolicyRepository;
import com.wms.order.orchestration.repository.WaveBuildExecutionRepository;
import lombok.extern.slf4j.Slf4j;
import org.bson.Document;
import org.springframework.beans.factory.annotation.Qualifier;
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

@Slf4j
@Service
public class OrderValidationAndWaveReleaseService {

    private static final String ORDERS_COLLECTION = "sales_orders";
    private static final String OUTBOUND_ORDERS_TOPIC = "wms.outbound.orders";

    private final MongoTemplate mongoTemplate;
    private final WaveBuildExecutionRepository waveExecRepository;
    private final StorerWaveAllocationPolicyRepository policyRepository;
    private final RestClient catalogClient;
    private final RestClient inventoryClient;
    private final RestClient pickingClient;
    private final OutboxPublisher outboxPublisher;

    public OrderValidationAndWaveReleaseService(
            MongoTemplate mongoTemplate,
            WaveBuildExecutionRepository waveExecRepository,
            StorerWaveAllocationPolicyRepository policyRepository,
            @Qualifier("waveCatalogClient") RestClient catalogClient,
            @Qualifier("waveInventoryClient") RestClient inventoryClient,
            @Qualifier("wavePickingClient") RestClient pickingClient,
            OutboxPublisher outboxPublisher) {
        this.mongoTemplate = mongoTemplate;
        this.waveExecRepository = waveExecRepository;
        this.policyRepository = policyRepository;
        this.catalogClient = catalogClient;
        this.inventoryClient = inventoryClient;
        this.pickingClient = pickingClient;
        this.outboxPublisher = outboxPublisher;
    }

    /**
     * Phase 1 - Step 2: Order Validation (Customer/Storer, SKU status, Qty > 0, Credit/Admin Holds).
     * Sets status = VALIDATED or VALIDATION_REJECTED so invalid orders can be corrected & resubmitted.
     */
    @Transactional
    @SuppressWarnings("unchecked")
    public Map<String, Object> validateSalesOrder(String orderNumber) {
        String tenantId = TenantContext.getTenantId();
        String warehouseId = requireWarehouseId();

        Document order = findOrder(tenantId, warehouseId, orderNumber);
        List<String> errors = new ArrayList<>();

        String storer = str(order.get("ownerCustomerCode"));
        if (storer.isBlank()) storer = str(order.get("customerCode"));
        if (storer.isBlank()) {
            errors.add("Missing Customer / Storer code");
        }
        if (Boolean.TRUE.equals(order.get("creditHold")) || Boolean.TRUE.equals(order.get("adminHold"))) {
            errors.add("Order is on Credit/Administrative Hold");
        }

        List<?> lines = order.get("lines") instanceof List<?> l ? l : List.of();
        if (lines.isEmpty()) {
            errors.add("Sales Order has zero detail lines");
        }

        for (Object obj : lines) {
            if (!(obj instanceof Map<?, ?> line)) continue;
            String sku = str(line.get("skuCode"));
            double qty = parseDouble(line.get("orderedQty"), parseDouble(line.get("quantity"), 0.0));
            if (sku.isBlank()) {
                errors.add("Line missing skuCode");
                continue;
            }
            if (qty <= 0.0) {
                errors.add("SKU " + sku + " has invalid orderedQty <= 0");
            }
            try {
                Map<String, Object> skuResp = catalogClient.get()
                        .uri("/api/v1/catalog/items/{skuCode}", sku)
                        .header("X-Tenant-Id", tenantId)
                        .header("X-Warehouse-Id", warehouseId)
                        .retrieve()
                        .body(Map.class);
                if (skuResp != null && skuResp.get("data") instanceof Map<?, ?> item) {
                    String skuStatus = str(item.get("status")).toUpperCase();
                    if (!skuStatus.isBlank() && !"ACTIVE".equals(skuStatus)) {
                        errors.add("SKU " + sku + " is in non-active status: " + skuStatus);
                    }
                }
            } catch (Exception ignored) {
            }
        }

        boolean valid = errors.isEmpty();
        order.put("status", valid ? "VALIDATED" : "VALIDATION_REJECTED");
        order.put("validationErrors", errors);
        order.put("validatedAt", Instant.now());
        mongoTemplate.save(order, ORDERS_COLLECTION);

        outboxPublisher.recordEvent(
                tenantId,
                "SalesOrder",
                String.valueOf(order.get("_id")),
                valid ? "ORDER_VALIDATED" : "ORDER_VALIDATION_REJECTED",
                OUTBOUND_ORDERS_TOPIC,
                Map.of(
                        "tenantId", tenantId,
                        "warehouseId", warehouseId,
                        "orderNumber", orderNumber.trim().toUpperCase(),
                        "status", order.get("status"),
                        "errors", errors
                )
        );
        return new LinkedHashMap<>(order);
    }

    /**
     * Phase 2 - Step 6 Exception Path: Unallocates reserved inventory on a wave so stock can be fixed & re-allocated.
     */
    @Transactional
    public WaveBuildExecutionRecord unallocateWave(String waveNumber, String operatorId) {
        String tenantId = TenantContext.getTenantId();
        String warehouseId = requireWarehouseId();

        WaveBuildExecutionRecord wave = waveExecRepository
                .findByTenantIdAndWarehouseIdAndWaveNumber(tenantId, warehouseId, waveNumber.trim().toUpperCase())
                .orElseThrow(() -> new IllegalArgumentException("Wave not found: " + waveNumber));

        if (wave.getAllocatedLines() != null) {
            for (AllocatedWaveLine line : wave.getAllocatedLines()) {
                try {
                    Map<String, Object> relBody = new LinkedHashMap<>();
                    relBody.put("referenceDocumentType", "WAVE");
                    relBody.put("referenceDocumentNumber", wave.getWaveNumber());
                    relBody.put("skuCode", line.getSkuCode());
                    relBody.put("uom", "EACH");
                    relBody.put("locationCode", line.getLocationCode());
                    relBody.put("lpn", line.getLpn());
                    relBody.put("lotNumber", line.getLotNumber() != null ? line.getLotNumber() : "NONE");
                    relBody.put("quantity", line.getAllocatedQty());
                    relBody.put("operatorId", operatorId != null ? operatorId : "WAVE_PLANNER");

                    inventoryClient.post()
                            .uri("/api/v1/inventory/release-reservation")
                            .contentType(MediaType.APPLICATION_JSON)
                            .header("X-Tenant-Id", tenantId)
                            .header("X-Warehouse-Id", warehouseId)
                            .body(relBody)
                            .retrieve()
                            .body(Map.class);
                } catch (Exception ex) {
                    log.warn("Release reservation fallback on unallocate wave {}: {}", waveNumber, ex.getMessage());
                }
            }
        }

        for (String orderNo : wave.getIncludedOrderNumbers()) {
            Document ord = findOrder(tenantId, warehouseId, orderNo);
            ord.put("status", "WAVED");
            mongoTemplate.save(ord, ORDERS_COLLECTION);
        }

        wave.setAllocatedLines(new ArrayList<>());
        wave.setTotalAllocatedUnits(0.0);
        wave.setStatus("BUILT_AWAITING_ALLOCATION");
        return waveExecRepository.save(wave);
    }

    /**
     * Phase 2 - Steps 8 & 9: Explicit Wave Release -> Triggers Pickslip Generation & RDT release.
     */
    @Transactional
    public WaveBuildExecutionRecord releaseWave(String waveNumber, String operatorId) {
        String tenantId = TenantContext.getTenantId();
        String warehouseId = requireWarehouseId();

        WaveBuildExecutionRecord wave = waveExecRepository
                .findByTenantIdAndWarehouseIdAndWaveNumber(tenantId, warehouseId, waveNumber.trim().toUpperCase())
                .orElseThrow(() -> new IllegalArgumentException("Wave not found: " + waveNumber));

        if ("BUILD_FAILED".equals(wave.getStatus()) || "BUILT_AWAITING_ALLOCATION".equals(wave.getStatus())) {
            throw new IllegalStateException("Wave " + waveNumber + " must be allocated before Wave Release. Current: " + wave.getStatus());
        }

        StorerWaveAllocationPolicy policy = policyRepository
                .findByTenantIdAndWarehouseIdAndOwnerCustomerCodeAndSkuCode(
                        tenantId, warehouseId, wave.getOwnerCustomerCode(), "*")
                .orElseGet(StorerWaveAllocationPolicy::new);

        // Step 9: Pickslip Generation (printed / sent to RDT)
        try {
            Map<String, Object> slipReq = new LinkedHashMap<>();
            slipReq.put("slipType", "WAVE_PICK_SLIP");
            slipReq.put("waveNumber", wave.getWaveNumber());
            slipReq.put("autoSpoolToPrinter", policy.isAutoGeneratePickSlip());
            slipReq.put("generatedByOperatorId", operatorId != null ? operatorId : "WAVE_PLANNER");

            pickingClient.post()
                    .uri("/api/v1/picking/pickslips/generate")
                    .contentType(MediaType.APPLICATION_JSON)
                    .header("X-Tenant-Id", tenantId)
                    .header("X-Warehouse-Id", warehouseId)
                    .body(slipReq)
                    .retrieve()
                    .body(Map.class);
        } catch (Exception ex) {
            log.warn("Wave release pickslip generation fallback for {}: {}", waveNumber, ex.getMessage());
        }

        wave.setStatus("WAVE_RELEASED");
        WaveBuildExecutionRecord saved = waveExecRepository.save(wave);

        outboxPublisher.recordEvent(
                tenantId,
                "WaveBuildExecutionRecord",
                saved.getId(),
                "WAVE_RELEASED_TO_RDT",
                OUTBOUND_ORDERS_TOPIC,
                Map.of(
                        "tenantId", tenantId,
                        "warehouseId", warehouseId,
                        "waveNumber", saved.getWaveNumber(),
                        "status", "WAVE_RELEASED"
                )
        );
        return saved;
    }

    private Document findOrder(String tenantId, String warehouseId, String orderNumber) {
        Document order = mongoTemplate.findOne(
                new Query(Criteria.where("tenantId").is(tenantId)
                        .and("warehouseId").is(warehouseId)
                        .and("orderNumber").is(orderNumber.trim().toUpperCase())),
                Document.class,
                ORDERS_COLLECTION
        );
        if (order == null) {
            throw new IllegalArgumentException("Sales Order not found: " + orderNumber);
        }
        return order;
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

    /**
     * Phase 1 - Step 2 Exception Path: Corrects a VALIDATION_REJECTED Sales Order and resubmits for validation.
     */
    @Transactional
    public Map<String, Object> resubmitSalesOrder(String orderNumber, Map<String, Object> updates) {
        String tenantId = TenantContext.getTenantId();
        String warehouseId = requireWarehouseId();

        Document order = findOrder(tenantId, warehouseId, orderNumber);
        if (updates != null) {
            if (updates.get("ownerCustomerCode") != null) {
                order.put("ownerCustomerCode", String.valueOf(updates.get("ownerCustomerCode")).trim().toUpperCase());
            }
            if (updates.get("creditHold") != null) {
                order.put("creditHold", Boolean.parseBoolean(String.valueOf(updates.get("creditHold"))));
            }
            if (updates.get("adminHold") != null) {
                order.put("adminHold", Boolean.parseBoolean(String.valueOf(updates.get("adminHold"))));
            }
            if (updates.get("lines") instanceof List<?> newLines && !newLines.isEmpty()) {
                order.put("lines", newLines);
            }
        }
        order.put("status", "RESUBMITTED");
        mongoTemplate.save(order, ORDERS_COLLECTION);

        return validateSalesOrder(orderNumber);
    }

    /**
     * Phase 5 - Step 20: Transitions included Sales Orders to SHIPPED / CLOSED after Ship Confirmation.
     */
    @Transactional
    public List<String> markOrdersShippedAndClosed(List<String> orderNumbers, String mbolNumber, String loadNumber) {
        String tenantId = TenantContext.getTenantId();
        String warehouseId = requireWarehouseId();
        List<String> closedOrders = new ArrayList<>();

        if (orderNumbers == null) return closedOrders;
        for (String rawOrderNo : orderNumbers) {
            if (rawOrderNo == null || rawOrderNo.isBlank()) continue;
            String orderNo = rawOrderNo.trim().toUpperCase();
            Document order = mongoTemplate.findOne(
                    new Query(Criteria.where("tenantId").is(tenantId)
                            .and("warehouseId").is(warehouseId)
                            .and("orderNumber").is(orderNo)),
                    Document.class,
                    ORDERS_COLLECTION
            );
            if (order != null) {
                order.put("status", "CLOSED");
                order.put("shipmentStatus", "SHIPPED");
                order.put("mbolNumber", mbolNumber);
                order.put("loadNumber", loadNumber);
                order.put("closedAt", Instant.now());
                mongoTemplate.save(order, ORDERS_COLLECTION);
                closedOrders.add(orderNo);
            }
        }
        return closedOrders;
    }
}