package com.wms.picking.cartonization.client;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.core.ParameterizedTypeReference;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;

import java.util.List;
import java.util.Map;

@Slf4j
@Component
public class CatalogDimensionClient {

    private final RestClient catalogRestClient;

    public CatalogDimensionClient(@Qualifier("catalogRestClient") RestClient catalogRestClient) {
        this.catalogRestClient = catalogRestClient;
    }

    @Data
    @Builder
    @NoArgsConstructor
    @AllArgsConstructor
    public static class ItemPackSpec {
        private String skuCode;
        private String description;
        private double lengthCm;
        private double widthCm;
        private double heightCm;
        private double weightKg;
        private boolean shipInOwnContainer;

        public double getVolumeCcm() {
            return lengthCm * widthCm * heightCm;
        }
    }

    public ItemPackSpec resolveItemSpec(
            String tenantId,
            String warehouseId,
            String skuCode,
            String uom,
            Double overrideLengthCm,
            Double overrideWidthCm,
            Double overrideHeightCm,
            Double overrideWeightKg,
            Boolean overrideSioc) {

        double length = 15.0;
        double width = 10.0;
        double height = 8.0;
        double weight = 0.5;
        boolean sioc = "ROLL".equalsIgnoreCase(uom) || "PALLET".equalsIgnoreCase(uom);
        String description = skuCode;

        try {
            Map<String, Object> response = catalogRestClient.get()
                    .uri("/api/v1/catalog/skus/master/{skuCode}", skuCode)
                    .header("X-Tenant-Id", tenantId)
                    .header("X-Warehouse-Id", warehouseId)
                    .retrieve()
                    .body(new ParameterizedTypeReference<>() {});

            if (response != null && response.get("data") instanceof Map<?, ?> data) {
                if (data.get("description") != null) {
                    description = String.valueOf(data.get("description"));
                }

                // Check customAttributes for shipInOwnContainer flag
                if (data.get("customAttributes") instanceof Map<?, ?> attrs) {
                    if (attrs.get("shipInOwnContainer") != null) {
                        sioc = Boolean.parseBoolean(String.valueOf(attrs.get("shipInOwnContainer")));
                    }
                }

                // Match UOM dimensions from uomConversions if available
                if (data.get("uomConversions") instanceof List<?> conversions) {
                    for (Object convObj : conversions) {
                        if (convObj instanceof Map<?, ?> conv) {
                            String fromUom = conv.get("fromUom") != null ? String.valueOf(conv.get("fromUom")) : "";
                            if (uom != null && uom.equalsIgnoreCase(fromUom)) {
                                if (conv.get("lengthCm") != null) length = Double.parseDouble(String.valueOf(conv.get("lengthCm")));
                                if (conv.get("widthCm") != null) width = Double.parseDouble(String.valueOf(conv.get("widthCm")));
                                if (conv.get("heightCm") != null) height = Double.parseDouble(String.valueOf(conv.get("heightCm")));
                                if (conv.get("weightKg") != null) weight = Double.parseDouble(String.valueOf(conv.get("weightKg")));
                                break;
                            }
                        }
                    }
                }
            }
        } catch (Exception ex) {
            log.warn("Catalog SKU dimension lookup failed for sku={}, using defaults/overrides: {}",
                    skuCode, ex.getMessage());
        }

        if (overrideLengthCm != null && overrideLengthCm > 0) length = overrideLengthCm;
        if (overrideWidthCm != null && overrideWidthCm > 0) width = overrideWidthCm;
        if (overrideHeightCm != null && overrideHeightCm > 0) height = overrideHeightCm;
        if (overrideWeightKg != null && overrideWeightKg > 0) weight = overrideWeightKg;
        if (overrideSioc != null) sioc = overrideSioc;

        return ItemPackSpec.builder()
                .skuCode(skuCode)
                .description(description)
                .lengthCm(length)
                .widthCm(width)
                .heightCm(height)
                .weightKg(weight)
                .shipInOwnContainer(sioc)
                .build();
    }
}