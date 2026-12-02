package com.wms.inventory.kitting.model;

import com.wms.common.model.TenantAwareDocument;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import lombok.Data;
import lombok.EqualsAndHashCode;
import org.springframework.data.mongodb.core.index.CompoundIndex;
import org.springframework.data.mongodb.core.mapping.Document;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

@Data
@EqualsAndHashCode(callSuper = true)
@Document(collection = "kit_bill_of_materials")
@CompoundIndex(name = "idx_tenant_wh_bom_code", def = "{'tenantId': 1, 'warehouseId': 1, 'bomCode': 1}", unique = true)
@CompoundIndex(name = "idx_tenant_wh_kit_sku", def = "{'tenantId': 1, 'warehouseId': 1, 'kitSkuCode': 1, 'status': 1}")
public class KitBillOfMaterials extends TenantAwareDocument {

    @NotBlank
    private String bomCode;                    // e.g., BOM-TX-SWATCH-KIT-01

    @NotBlank
    private String kitSkuCode;                 // Parent finished kit SKU (e.g., KIT-SWATCH-BUNDLE-2026)

    @NotBlank
    private String kitDescription;

    private String kitUom = "KIT";
    private String ownerCustomerCode;          // Optional 3PL brand owner

    // BUNDLE_KIT | LIGHT_ASSEMBLY | DISPLAY_SHIPPER | SUB_ASSEMBLY
    private String assemblyType = "BUNDLE_KIT";

    // Number of finished kit units yielded per 1 batch of components (default 1.0)
    private Double yieldQuantity = 1.0;

    private String defaultAssemblyStationCode = "KIT-STN-01";
    private Double estimatedMinutesPerKit = 5.0;
    private Double standardLaborCostPerKit = 25.0;
    private String currency = "INR";

    private boolean allowSubstituteComponents = true;
    private boolean autoDeKitAllowed = true;

    // ACTIVE | DRAFT | OBSOLETE
    private String status = "ACTIVE";

    @Valid
    @NotEmpty
    private List<KitBomComponent> components = new ArrayList<>();

    private Map<String, Object> customAttributes;
}