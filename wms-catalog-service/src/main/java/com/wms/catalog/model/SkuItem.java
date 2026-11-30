package com.wms.catalog.model;

import com.wms.common.model.TenantAwareDocument;
import lombok.Data;
import lombok.EqualsAndHashCode;
import org.springframework.data.mongodb.core.mapping.Document;

@Data
@EqualsAndHashCode(callSuper = true)
@Document(collection = "skus")
public class SkuItem extends TenantAwareDocument {
    private String skuCode;
    private String description;
    private String baseUom;
    private String storageClass;
    private java.util.Map<String, Object> customAttributes;
}
