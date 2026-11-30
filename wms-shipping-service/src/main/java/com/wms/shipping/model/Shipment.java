package com.wms.shipping.model;

import com.wms.common.model.TenantAwareDocument;
import lombok.Data;
import lombok.EqualsAndHashCode;
import org.springframework.data.mongodb.core.mapping.Document;

@Data
@EqualsAndHashCode(callSuper = true)
@Document(collection = "shipments")
public class Shipment extends TenantAwareDocument {
    private String orderNumber;
    private String carrierCode;
    private String trackingNumber;
    private String manifestId;
    private String status;
}
