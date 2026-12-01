package com.wms.picking.execution.client;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.core.ParameterizedTypeReference;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

@Slf4j
@Component
public class CatalogLocationClient {

    private final RestClient catalogRestClient;

    public CatalogLocationClient(@Qualifier("catalogRestClient") RestClient catalogRestClient) {
        this.catalogRestClient = catalogRestClient;
    }

    @Data
    @Builder
    @NoArgsConstructor
    @AllArgsConstructor
    public static class LocationMeta {
        private String locationCode;
        private String zoneCode;
        private int pickSequence;
    }

    public Map<String, LocationMeta> loadLocationMetadata(String tenantId, String warehouseId) {
        Map<String, LocationMeta> map = new HashMap<>();
        try {
            Map<String, Object> response = catalogRestClient.get()
                    .uri(uriBuilder -> uriBuilder
                            .path("/api/v1/catalog/locations")
                            .queryParam("warehouseId", warehouseId)
                            .build())
                    .header("X-Tenant-Id", tenantId)
                    .header("X-Warehouse-Id", warehouseId)
                    .retrieve()
                    .body(new ParameterizedTypeReference<>() {});

            if (response != null && response.get("data") instanceof List<?> list) {
                for (Object item : list) {
                    if (item instanceof Map<?, ?> row) {
                        String code = String.valueOf(row.get("locationCode"));
                        String zone = row.get("zoneCode") != null
                                ? String.valueOf(row.get("zoneCode"))
                                : deriveZoneFromLocation(code);
                        int seq = row.get("pickSequence") != null
                                ? Integer.parseInt(String.valueOf(row.get("pickSequence")))
                                : 9999;
                        map.put(code, LocationMeta.builder()
                                .locationCode(code)
                                .zoneCode(zone)
                                .pickSequence(seq)
                                .build());
                    }
                }
            }
        } catch (Exception ex) {
            log.warn("Catalog location metadata unavailable for tenant={}, using location prefix fallback: {}",
                    tenantId, ex.getMessage());
        }
        return map;
    }

    public String deriveZoneFromLocation(String locationCode) {
        if (locationCode == null || locationCode.isBlank()) {
            return "ZONE_GENERAL";
        }
        int dashIdx = locationCode.indexOf('-');
        return dashIdx > 0 ? locationCode.substring(0, dashIdx) : locationCode;
    }
}