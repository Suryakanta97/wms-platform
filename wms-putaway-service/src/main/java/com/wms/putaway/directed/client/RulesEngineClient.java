package com.wms.putaway.directed.client;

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

import java.util.HashMap;
import java.util.Map;

@Slf4j
@Component
public class RulesEngineClient {

    private final RestClient rulesRestClient;

    public RulesEngineClient(@Qualifier("rulesRestClient") RestClient rulesRestClient) {
        this.rulesRestClient = rulesRestClient;
    }

    @Data
    @Builder
    @NoArgsConstructor
    @AllArgsConstructor
    public static class PutawayRecommendation {
        private String strategy;
        private String targetZone;
        private String targetBin;
        private String matchedRuleName;
    }

    public PutawayRecommendation evaluatePutaway(
            String tenantId,
            String warehouseId,
            String skuCode,
            String storageClass,
            String velocityClass,
            String uom) {

        Map<String, Object> factPayload = new HashMap<>();
        factPayload.put("tenantId", tenantId);
        factPayload.put("skuCode", skuCode);
        factPayload.put("storageClass", storageClass != null ? storageClass : "AMBIENT");
        factPayload.put("orderPriority", velocityClass != null ? velocityClass : "NORMAL");

        try {
            Map<String, Object> response = rulesRestClient.post()
                    .uri("/api/v1/rules/evaluate/PUTAWAY")
                    .header("X-Tenant-Id", tenantId)
                    .header("X-Warehouse-Id", warehouseId)
                    .contentType(MediaType.APPLICATION_JSON)
                    .body(factPayload)
                    .retrieve()
                    .body(new ParameterizedTypeReference<>() {});

            if (response != null && response.get("data") instanceof Map<?, ?> dataMap) {
                String strategy = dataMap.get("recommendedStrategy") != null
                        ? String.valueOf(dataMap.get("recommendedStrategy"))
                        : "DIRECTED_ZONE";
                String zone = dataMap.get("targetZone") != null
                        ? String.valueOf(dataMap.get("targetZone"))
                        : resolveDefaultZone(storageClass, uom);
                String ruleName = dataMap.get("matchedRuleName") != null
                        ? String.valueOf(dataMap.get("matchedRuleName"))
                        : "DEFAULT_FALLBACK";

                return PutawayRecommendation.builder()
                        .strategy(strategy)
                        .targetZone(zone)
                        .targetBin(deriveDefaultBinForZone(zone, velocityClass))
                        .matchedRuleName(ruleName)
                        .build();
            }
        } catch (Exception ex) {
            log.warn("Rules service unavailable for tenant={} sku={}, using storageClass fallback: {}",
                    tenantId, skuCode, ex.getMessage());
        }

        String fallbackZone = resolveDefaultZone(storageClass, uom);
        return PutawayRecommendation.builder()
                .strategy("STORAGE_CLASS_FALLBACK")
                .targetZone(fallbackZone)
                .targetBin(deriveDefaultBinForZone(fallbackZone, velocityClass))
                .matchedRuleName("LOCAL_STORAGE_CLASS_FALLBACK")
                .build();
    }

    private String resolveDefaultZone(String storageClass, String uom) {
        if ("ROLL".equalsIgnoreCase(uom) || "ROLL_RACK".equalsIgnoreCase(storageClass)) {
            return "ZONE_ROLL_RACK_01";
        }
        if ("CHILLED".equalsIgnoreCase(storageClass)) {
            return "ZONE_CHILLED_A04";
        }
        if ("HAZMAT".equalsIgnoreCase(storageClass)) {
            return "ZONE_HAZMAT_H01";
        }
        if ("HIGH_VALUE".equalsIgnoreCase(storageClass)) {
            return "ZONE_CAGE_01";
        }
        return "ZONE_RESERVE_A01";
    }

    private String deriveDefaultBinForZone(String zoneCode, String velocityClass) {
        String aisle = "A".equalsIgnoreCase(velocityClass) ? "A01" : "A02";
        return zoneCode + "-" + aisle + "-R01-B01";
    }
}