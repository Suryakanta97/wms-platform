package com.wms.order.model;

import com.wms.common.model.TenantAwareDocument;
import lombok.Data;
import lombok.EqualsAndHashCode;
import org.springframework.data.mongodb.core.mapping.Document;

@Data
@EqualsAndHashCode(callSuper = true)
@Document(collection = "sales_orders")
public class SalesOrder extends TenantAwareDocument {
    private String orderNumber;
    private String waveId;
    private String skuCode;
    private Integer requestedQty;
    private String priority;
    private String status;
}
