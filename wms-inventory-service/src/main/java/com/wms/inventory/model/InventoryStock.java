package com.wms.inventory.model;

import com.wms.common.model.TenantAwareDocument;
import lombok.Data;
import lombok.EqualsAndHashCode;
import org.springframework.data.mongodb.core.mapping.Document;

@Data
@EqualsAndHashCode(callSuper = true)
@Document(collection = "inventory_stock")
public class InventoryStock extends TenantAwareDocument {
    private String skuCode;
    private String binId;
    private String lpn;
    private Integer onHandQty;
    private Integer allocatedQty;
    private Integer availableQty;
    private java.util.Map<String, Object> attributes;
}
