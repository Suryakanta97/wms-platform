package com.wms.picking.model;

import com.wms.common.model.TenantAwareDocument;
import lombok.Data;
import lombok.EqualsAndHashCode;
import org.springframework.data.mongodb.core.mapping.Document;

@Data
@EqualsAndHashCode(callSuper = true)
@Document(collection = "pick_tasks")
public class PickTask extends TenantAwareDocument {
    private String orderNumber;
    private String waveId;
    private String skuCode;
    private String sourceBin;
    private Integer pickQty;
    private String cartonLpn;
    private String status;
}
