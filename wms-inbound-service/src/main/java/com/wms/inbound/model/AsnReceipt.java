package com.wms.inbound.model;

import com.wms.common.model.TenantAwareDocument;
import lombok.Data;
import lombok.EqualsAndHashCode;
import org.springframework.data.mongodb.core.mapping.Document;

@Data
@EqualsAndHashCode(callSuper = true)
@Document(collection = "asn_receipts")
public class AsnReceipt extends TenantAwareDocument {
    private String asnNumber;
    private String poNumber;
    private String skuCode;
    private Integer expectedQty;
    private Integer receivedQty;
    private String lpn;
    private String status;
}
