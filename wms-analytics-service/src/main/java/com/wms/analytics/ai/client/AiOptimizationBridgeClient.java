package com.wms.analytics.ai.client;

import com.wms.analytics.kpi.client.CrossServiceSnapshotClient.SnapshotRow;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;

import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

@Slf4j
@Component
public class AiOptimizationBridgeClient {

    private final RestClient putawayRestClient;
    private final RestClient inventoryRestClient;

    public AiOptimizationBridgeClient(
            @Qualifier("putawayRestClient") RestClient putawayRestClient,
            @Qualifier("inventoryRestClient") RestClient inventoryRestClient) {
        this.putawayRestClient = putawayRestClient;
        this.inventoryRestClient = inventoryRestClient;
    }

    @SuppressWarnings("unchecked")
    public List<SnapshotRow> fetchReplenishmentRules(String tenantId, String warehouseId) {
        try {
            Map<String, Object> response = putawayRestClient.get()
                    .uri("/api/v1/putaway/replenishment/rules")
                    .header("X-Tenant-Id", tenantId)
                    .header("X-Warehouse-Id", warehouseId)
                    .retrieve()
                    .body(Map.class);

            if (response != null && response.get("data") instanceof List<?> rawList) {
                List<SnapshotRow> rows = new ArrayList<>();
                for (Object item : rawList) {
                    if (item instanceof Map<?, ?> mapItem) {
                        SnapshotRow row = new SnapshotRow();
                        mapItem.forEach((k, v) -> row.put(String.valueOf(k), v));
                        rows.add(row);
                    }
                }
                return rows;
            }
        } catch (Exception ex) {
            log.warn("AI bridge fallback fetching replenishment rules: {}", ex.getMessage());
        }
        return List.of();
    }

    /**
     * Pushes AI-recommended minThresholdQty and maxCapacityQty to Module 11 (wms-putaway-service).
     */
    public void upsertReplenishmentRuleThreshold(
            String tenantId,
            String warehouseId,
            String skuCode,
            String pickFaceLocationCode,
            double minThresholdQty,
            double maxCapacityQty,
            double replenishQty) {

        Map<String, Object> body = new LinkedHashMap<>();
        body.put("skuCode", skuCode);
        body.put("pickFaceLocationCode", pickFaceLocationCode);
        body.put("minThresholdQty", minThresholdQty);
        body.put("maxCapacityQty", maxCapacityQty);
        body.put("replenishQty", replenishQty);
        body.put("autoTriggerOnShortPick", true);
        body.put("active", true);

        putawayRestClient.post()
                .uri("/api/v1/putaway/replenishment/rules")
                .contentType(MediaType.APPLICATION_JSON)
                .header("X-Tenant-Id", tenantId)
                .header("X-Warehouse-Id", warehouseId)
                .body(body)
                .retrieve()
                .body(Map.class);
    }

    /**
     * Dispatches a targeted blind Cycle Count order in Module 13 (wms-inventory-service)
     * to investigate AI-detected shrinkage or short-pick variance anomalies.
     */
    @SuppressWarnings("unchecked")
    public String triggerTargetedCycleCount(
            String tenantId,
            String warehouseId,
            String skuCode,
            String locationCode,
            String operatorId) {

        Map<String, Object> body = new LinkedHashMap<>();
        body.put("countType", skuCode != null && !skuCode.isBlank() ? "BY_SKU" : "BY_LOCATION");
        body.put("blindCount", true);
        if (skuCode != null && !skuCode.isBlank()) {
            body.put("targetSkuCodes", List.of(skuCode));
        }
        if (locationCode != null && !locationCode.isBlank()) {
            body.put("targetLocationCodes", List.of(locationCode));
        }
        body.put("scheduledDate", LocalDate.now(ZoneOffset.UTC).toString());
        body.put("assignedOperatorId", operatorId != null ? operatorId : "OP_AUDIT_01");

        Map<String, Object> response = inventoryRestClient.post()
                .uri("/api/v1/inventory/cycle-counts")
                .contentType(MediaType.APPLICATION_JSON)
                .header("X-Tenant-Id", tenantId)
                .header("X-Warehouse-Id", warehouseId)
                .body(body)
                .retrieve()
                .body(Map.class);

        if (response != null && response.get("data") instanceof Map<?, ?> dataMap) {
            Object countNo = dataMap.get("countNumber");
            if (countNo != null) {
                return String.valueOf(countNo);
            }
        }
        return "CC-AI-TRIGGERED";
    }
}