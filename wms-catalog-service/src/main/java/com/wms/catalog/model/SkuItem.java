package com.wms.catalog.model;

import com.wms.common.model.TenantAwareDocument;
import jakarta.validation.constraints.NotBlank;
import lombok.Data;
import lombok.EqualsAndHashCode;
import org.springframework.data.mongodb.core.index.CompoundIndex;
import org.springframework.data.mongodb.core.mapping.Document;

import java.util.List;
import java.util.Map;

@Data
@EqualsAndHashCode(callSuper = true)
@Document(collection = "skus")
@CompoundIndex(name = "idx_tenant_sku", def = "{'tenantId': 1, 'skuCode': 1}", unique = true)
public class SkuItem extends TenantAwareDocument {

    @NotBlank
    private String skuCode;

    @NotBlank
    private String description;

    private String category;           // YARN | GREIGE_FABRIC | FINISHED_GARMENT | PHARMA | ELECTRONICS

    @NotBlank
    private String baseUom;            // EACH | KG | METER | ROLL

    private String storageClass;       // AMBIENT | CHILLED | HAZMAT | ROLL_RACK
    private String velocityClass;      // A | B | C (for ABC slotting & putaway rules)

    // Tracking & Quality Flags (Customer-configurable per SKU)
    private boolean lotTracked;
    private boolean serialTracked;
    private boolean expiryTracked;
    private Integer shelfLifeDays;
    private boolean qcRequiredOnReceipt;
    private Double qcSamplingPercent;  // e.g., 10.0 for 10% sampling inspection

    // Replenishment thresholds for Pick-Face locations
    private Integer minPickFaceQty;
    private Integer maxPickFaceQty;

    private List<UomConversion> uomConversions;

    // MongoDB Attribute Pattern for customer-specific fields (e.g., yarnCount: "30s", gsm: 180, shade: "NAVY")
    private Map<String, Object> customAttributes;

    private boolean active = true;
}