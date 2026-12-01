package com.wms.order.allocation.client;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.core.ParameterizedTypeReference;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

@Slf4j
@Component
public class AllocationIntegrationClient {

    private final RestClient rulesRestClient;
    private final RestClient inventoryRestClient;

    public AllocationIntegrationClient(
            @Qualifier("rulesRestClient") RestClient rulesRestClient,
            @Qualifier("inventoryRestClient") RestClient inventoryRestClient) {
        this.rulesRestClient = rulesRestClient;
        this.inventoryRestClient = inventoryRestClient;
    }

    @Data
    @Builder
    @NoArgsConstructor
    @AllArgsConstructor
    public static class RuleStrategyResult {
        private String strategy;
        private String matchedRuleName;
    }

    @Data
    @Builder
    @NoArgsConstructor
    @AllArgsConstructor
    public static class StockCandidate {
        private String locationCode;
        private String lpn;
        private String skuCode;
        private String uom;
        private String lotNumber;
        private LocalDate expiryDate;
        private double availableQty;
    }

    public RuleStrategyResult resolveAllocationStrategy(
            String tenantId, String warehouseId, String skuCode, String orderPriority, String explicitOverride) {

        if (explicitOverride != null && !explicitOverride.isBlank()) {
            return RuleStrategyResult.builder()
                    .strategy(explicitOverride.trim().toUpperCase())
                    .matchedRuleName("ORDER_OR_REQUEST_OVERRIDE")
                    .build();
        }

        Map<String, Object> factPayload = new HashMap<>();
        factPayload.put("tenantId", tenantId);
        factPayload.put("skuCode", skuCode);
        factPayload.put("orderPriority", orderPriority != null ? orderPriority : "NORMAL");

        try {
            Map<String, Object> response = rulesRestClient.post()
                    .uri("/api/v1/rules/evaluate/ALLOCATION")
                    .header("X-Tenant-Id", tenantId)
                    .header("X-Warehouse-Id", warehouseId)
                    .contentType(MediaType.APPLICATION_JSON)
                    .body(factPayload)
                    .retrieve()
                    .body(new ParameterizedTypeReference<>() {});

            if (response != null && response.get("data") instanceof Map<?, ?> data) {
                String strategy = data.get("recommendedStrategy") != null
                        ? String.valueOf(data.get("recommendedStrategy")).toUpperCase()
                        : "FEFO";
                String ruleName = data.get("matchedRuleName") != null
                        ? String.valueOf(data.get("matchedRuleName"))
                        : "DEFAULT_FALLBACK";
                return RuleStrategyResult.builder()
                        .strategy(strategy)
                        .matchedRuleName(ruleName)
                        .build();
            }
        } catch (Exception ex) {
            log.warn("Rules service unavailable for tenant={} sku={}, defaulting to FEFO: {}",
                    tenantId, skuCode, ex.getMessage());
        }

        return RuleStrategyResult.builder()
                .strategy("FEFO")
                .matchedRuleName("LOCAL_FEFO_DEFAULT")
                .build();
    }

    public List<StockCandidate> findAvailableCandidates(
            String tenantId, String warehouseId, String skuCode, String strategy) {

        String queryStrategy = "FEFO".equalsIgnoreCase(strategy) ? "FEFO" : "FIFO";
        List<StockCandidate> results = new ArrayList<>();

        try {
            Map<String, Object> response = inventoryRestClient.get()
                    .uri(uriBuilder -> uriBuilder
                            .path("/api/v1/inventory/candidates/{skuCode}")
                            .queryParam("strategy", queryStrategy)
                            .build(skuCode))
                    .header("X-Tenant-Id", tenantId)
                    .header("X-Warehouse-Id", warehouseId)
                    .retrieve()
                    .body(new ParameterizedTypeReference<>() {});

            if (response != null && response.get("data") instanceof List<?> list) {
                for (Object item : list) {
                    if (item instanceof Map<?, ?> row) {
                        String locationCode = String.valueOf(row.get("locationCode"));
                        // Exclude inbound receiving docks and quarantine zones from outbound order allocation
                        if (locationCode.startsWith("STAGE-") || locationCode.startsWith("ZONE-QUARANTINE")) {
                            continue;
                        }
                        double avail = row.get("availableQty") != null
                                ? Double.parseDouble(String.valueOf(row.get("availableQty")))
                                : 0.0;
                        if (avail <= 0.0) {
                            continue;
                        }

                        LocalDate expiryDate = (row.get("expiryDate") != null
                                && !"null".equalsIgnoreCase(String.valueOf(row.get("expiryDate"))))
                                ? LocalDate.parse(String.valueOf(row.get("expiryDate")))
                                : null;

                        results.add(StockCandidate.builder()
                                .locationCode(locationCode)
                                .lpn(String.valueOf(row.get("lpn")))
                                .skuCode(skuCode)
                                .uom(row.get("uom") != null ? String.valueOf(row.get("uom")) : "EACH")
                                .lotNumber(row.get("lotNumber") != null ? String.valueOf(row.get("lotNumber")) : "NONE")
                                .expiryDate(expiryDate)
                                .availableQty(avail)
                                .build());
                    }
                }
            }
        } catch (Exception ex) {
            throw new IllegalStateException("Failed querying inventory candidates for SKU " + skuCode + ": " + ex.getMessage(), ex);
        }

        if ("LIFO".equalsIgnoreCase(strategy)) {
            Collections.reverse(results);
        }
        return results;
    }

    public void reserveInventory(
            String tenantId, String warehouseId, String orderNumber,
            String locationCode, String lpn, String skuCode, String lotNumber,
            double quantity, String operatorId) {

        Map<String, Object> body = new HashMap<>();
        body.put("referenceDocumentType", "SALES_ORDER");
        body.put("referenceDocumentNumber", orderNumber);
        body.put("locationCode", locationCode);
        body.put("lpn", lpn);
        body.put("skuCode", skuCode);
        body.put("lotNumber", lotNumber != null ? lotNumber : "NONE");
        body.put("quantity", quantity);
        body.put("operatorId", operatorId != null ? operatorId : "ALLOCATION_ENGINE");

        inventoryRestClient.post()
                .uri("/api/v1/inventory/reserve")
                .header("X-Tenant-Id", tenantId)
                .header("X-Warehouse-Id", warehouseId)
                .contentType(MediaType.APPLICATION_JSON)
                .body(body)
                .retrieve()
                .toBodilessEntity();
    }

    public void releaseInventoryReservation(
            String tenantId, String warehouseId, String orderNumber,
            String locationCode, String lpn, String skuCode, String lotNumber,
            double quantity, String operatorId) {

        Map<String, Object> body = new HashMap<>();
        body.put("referenceDocumentType", "SALES_ORDER");
        body.put("referenceDocumentNumber", orderNumber);
        body.put("locationCode", locationCode);
        body.put("lpn", lpn);
        body.put("skuCode", skuCode);
        body.put("lotNumber", lotNumber != null ? lotNumber : "NONE");
        body.put("quantity", quantity);
        body.put("operatorId", operatorId != null ? operatorId : "ALLOCATION_ROLLBACK");

        inventoryRestClient.post()
                .uri("/api/v1/inventory/release-reservation")
                .header("X-Tenant-Id", tenantId)
                .header("X-Warehouse-Id", warehouseId)
                .contentType(MediaType.APPLICATION_JSON)
                .body(body)
                .retrieve()
                .toBodilessEntity();
    }
}