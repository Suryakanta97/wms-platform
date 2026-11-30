package com.wms.tenant.model;

import com.wms.common.model.TenantAwareDocument;
import lombok.Data;
import lombok.EqualsAndHashCode;
import org.springframework.data.mongodb.core.mapping.Document;

@Data
@EqualsAndHashCode(callSuper = true)
@Document(collection = "tenants")
public class Tenant extends TenantAwareDocument {
    private String tenantCode;
    private String companyName;
    private String isolationTier;
    private String status;
    private java.util.Map<String, Object> featureFlags;
}
