package com.wms.tenant.model;

import com.wms.common.model.TenantAwareDocument;
import jakarta.validation.constraints.NotBlank;
import lombok.Data;
import lombok.EqualsAndHashCode;
import org.springframework.data.mongodb.core.index.CompoundIndex;
import org.springframework.data.mongodb.core.mapping.Document;

import java.util.Map;

@Data
@EqualsAndHashCode(callSuper = true)
@Document(collection = "warehouses")
@CompoundIndex(name = "idx_tenant_wh_code", def = "{'tenantId': 1, 'warehouseCode': 1}", unique = true)
public class Warehouse extends TenantAwareDocument {

    @NotBlank
    private String warehouseCode;      // e.g., WH_BLR_01

    @NotBlank
    private String warehouseName;      // e.g., Bengaluru Electronic City Hub

    private String warehouseType;      // FULFILLMENT | TEXTILE_MILL | COLD_STORAGE | BONDED
    private String addressLine1;
    private String city;
    private String state;
    private String country;
    private String postalCode;
    private String timeZone;           // e.g., Asia/Kolkata
    private boolean active = true;

    // Customer-specific warehouse behavior overrides (e.g., negativeStockAllowed, gateCheckMandatory)
    private Map<String, Object> operationalConfig;
}