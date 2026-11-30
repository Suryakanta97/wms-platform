package com.wms.putaway.replenishment.client;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.core.ParameterizedTypeReference;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

@Slf4j
@Component
public class InventoryAndCatalogClient {

    private final RestClient catalogRestClient;
    private final RestClient inventoryRestClient;

    public InventoryAndCatalogClient(
            @Qualifier("catalogRestClient") RestClient catalogRestClient,
            @Qualifier("inventoryRestClient") RestClient inventoryRestClient) {
        this.catalogRestClient = catalogRestClient;
        this.inventoryRestClient = inventoryRestClient;
    }

    @Data
    @Builder
    @NoArgsConstructor
    @AllArgsConstructor
    public static class SkuReplenishmentConfig {
        private String skuCode;
        private String description;
        private String baseUom;
        private Double minPickFaceQty;
        private Double maxPickFaceQty;
        private boolean expiryTracked;
    }

    @Data
    @Builder
    @NoArgsConstructor
    @AllArgsConstructor
    public static class ReserveStockCandidate {
        private String locationCode;
        private String lpn;
        private String skuCode;
        private String uom;
        private String lotNumber;
        private LocalDate expiryDate;
        private double availableQty;
    }

    public SkuReplenishmentConfig getSkuConfig(String tenantId, String warehouseId, String skuCode) {
        try {
            Map<String, Object> response = catalogRestClient.get()
                    .uri("/api/v1/catalog/skus/master/{skuCode}", skuCode)
                    .header("X-Tenant-Id", tenantId)
                    .header("X-Warehouse-Id", warehouseId)
                    .retrieve()
                    .body(new ParameterizedTypeReference<>() {});

            if (response != null && response.get("data") instanceof Map<?, ?> data) {
                Double minQty = data.get("minPickFaceQty") != null
                        ? Double.parseDouble(String.valueOf(data.get("minPickFaceQty")))
                        : null;
                Double maxQty = data.get("maxPickFaceQty") != null
                        ? Double.parseDouble(String.valueOf(data.get("maxPickFaceQty")))
                        : null;
                boolean expiryTracked = data.get("expiryTracked") != null
                        && Boolean.parseBoolean(String.valueOf(data.get("expiryTracked")));

                return SkuReplenishmentConfig.builder()
                        .skuCode(skuCode)
                        .description(data.get("description") != null ? String.valueOf(data.get("description")) : null)
                        .baseUom(data.get("baseUom") != null ? String.valueOf(data.get("baseUom")) : "EACH")
                        .minPickFaceQty(minQty)
                        .maxPickFaceQty(maxQty)
                        .expiryTracked(expiryTracked)
                        .build();
            }
        } catch (Exception ex) {
            log.warn("Unable to fetch SKU master from catalog-service for sku={}: {}", skuCode, ex.getMessage());
        }
        return SkuReplenishmentConfig.builder().skuCode(skuCode).baseUom("EACH").build();
    }

    public double getCurrentPickFaceAvailableQty(
            String tenantId, String warehouseId, String skuCode, String pickLocationCode) {
        try {
            Map<String, Object> response = inventoryRestClient.get()
                    .uri(uriBuilder -> uriBuilder
                            .path("/api/v1/inventory/balances")
                            .queryParam("locationCode", pickLocationCode)
                            .build())
                    .header("X-Tenant-Id", tenantId)
                    .header("X-Warehouse-Id", warehouseId)
                    .retrieve()
                    .body(new ParameterizedTypeReference<>() {});

            if (response != null && response.get("data") instanceof List<?> list) {
                double total = 0.0;
                for (Object item : list) {
                    if (item instanceof Map<?, ?> row && skuCode.equalsIgnoreCase(String.valueOf(row.get("skuCode")))) {
                        Object availObj = row.get("availableQty");
                        if (availObj != null) {
                            total += Double.parseDouble(String.valueOf(availObj));
                        }
                    }
                }
                return total;
            }
        } catch (Exception ex) {
            log.warn("Unable to query pick-face balance for loc={} sku={}: {}",
                    pickLocationCode, skuCode, ex.getMessage());
        }
        return 0.0;
    }

    public List<ReserveStockCandidate> findReserveCandidates(
            String tenantId, String warehouseId, String skuCode, String strategy, String excludePickLocationCode) {
        List<ReserveStockCandidate> candidates = new ArrayList<>();
        try {
            Map<String, Object> response = inventoryRestClient.get()
                    .uri(uriBuilder -> uriBuilder
                            .path("/api/v1/inventory/candidates/{skuCode}")
                            .queryParam("strategy", strategy != null ? strategy : "FEFO")
                            .build(skuCode))
                    .header("X-Tenant-Id", tenantId)
                    .header("X-Warehouse-Id", warehouseId)
                    .retrieve()
                    .body(new ParameterizedTypeReference<>() {});

            if (response != null && response.get("data") instanceof List<?> list) {
                for (Object item : list) {
                    if (item instanceof Map<?, ?> row) {
                        String loc = String.valueOf(row.get("locationCode"));
                        // Exclude the target pick-face bin itself and inbound staging docks
                        if (loc.equalsIgnoreCase(excludePickLocationCode) || loc.startsWith("STAGE-")) {
                            continue;
                        }
                        double avail = row.get("availableQty") != null
                                ? Double.parseDouble(String.valueOf(row.get("availableQty")))
                                : 0.0;
                        if (avail <= 0.0) {
                            continue;
                        }
                        LocalDate exp = (row.get("expiryDate") != null && !"null".equals(String.valueOf(row.get("expiryDate"))))
                                ? LocalDate.parse(String.valueOf(row.get("expiryDate")))
                                : null;

                        candidates.add(ReserveStockCandidate.builder()
                                .locationCode(loc)
                                .lpn(String.valueOf(row.get("lpn")))
                                .skuCode(skuCode)
                                .uom(row.get("uom") != null ? String.valueOf(row.get("uom")) : "EACH")
                                .lotNumber(row.get("lotNumber") != null ? String.valueOf(row.get("lotNumber")) : "NONE")
                                .expiryDate(exp)
                                .availableQty(avail)
                                .build());
                    }
                }
            }
        } catch (Exception ex) {
            log.error("Failed querying reserve inventory candidates for sku={}: {}", skuCode, ex.getMessage());
            throw new IllegalStateException("Unable to query reserve inventory candidates: " + ex.getMessage(), ex);
        }
        return candidates;
    }
}