package com.wms.shipping.label.model;

import com.wms.common.model.TenantAwareDocument;
import jakarta.validation.constraints.NotBlank;
import lombok.Data;
import lombok.EqualsAndHashCode;
import org.springframework.data.mongodb.core.index.CompoundIndex;
import org.springframework.data.mongodb.core.mapping.Document;

import java.util.Map;

@Data
@EqualsAndHashCode(callSuper = true)
@Document(collection = "label_templates")
@CompoundIndex(name = "idx_tenant_wh_tpl_code", def = "{'tenantId': 1, 'warehouseId': 1, 'templateCode': 1}", unique = true)
public class LabelTemplate extends TenantAwareDocument {

    @NotBlank
    private String templateCode;               // e.g., ZPL-CARTON-STD, ZPL-PALLET-GS1, ZPL-SHIP-VRL

    @NotBlank
    private String templateName;

    // CARTON_LABEL | PALLET_LABEL | SHIPPING_LABEL
    @NotBlank
    private String labelType;

    // Optional filters so customers/carriers can override the tenant default template
    private String ownerCustomerCode;          // Sub-customer/brand owner inside a shared 3PL warehouse
    private String carrierCode;                // e.g., VRL_LOGISTICS | BLUEDART | DHL

    // ZPL | EPL | PDF_JSON
    @NotBlank
    private String formatLanguage = "ZPL";

    private Integer dpi = 203;                 // 203 | 300
    private Double widthInches = 4.0;
    private Double heightInches = 6.0;

    // Raw ZPL template with {{token}} placeholders (e.g., {{cartonLpn}}, {{sscc18Barcode}}, {{trackingNumber}})
    @NotBlank
    private String templateContent;

    private boolean defaultForType = false;
    private boolean active = true;

    private Map<String, Object> customAttributes;
}