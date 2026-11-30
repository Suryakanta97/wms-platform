package com.wms.catalog.model;

import com.wms.common.model.TenantAwareDocument;
import jakarta.validation.constraints.NotBlank;
import lombok.Data;
import lombok.EqualsAndHashCode;
import org.springframework.data.mongodb.core.index.CompoundIndex;
import org.springframework.data.mongodb.core.mapping.Document;

import java.util.Map;

@Data
@EqualsAndHashCode(callSuper = true)
@Document(collection = "business_partners")
@CompoundIndex(name = "idx_tenant_partner", def = "{'tenantId': 1, 'partnerType': 1, 'partnerCode': 1}", unique = true)
public class BusinessPartner extends TenantAwareDocument {

    @NotBlank
    private String partnerCode;        // e.g., SUP-YARN-01 or CUST-RETAIL-09

    @NotBlank
    private String partnerType;        // SUPPLIER | CUSTOMER | CARRIER | KNITTING_VENDOR

    @NotBlank
    private String name;

    private String contactPerson;
    private String email;
    private String phone;
    private String taxId;              // GSTIN / VAT / EIN
    private String address;
    private String city;
    private String country;
    private String ediQualifierId;     // ISA/GS ID for EDI 850/856/940/945

    // Customer-specific preferences (e.g., preferredCarrier, labelTemplate, allowPartialShipment, minShelfLifePct)
    private Map<String, Object> partnerPreferences;

    private boolean active = true;
}