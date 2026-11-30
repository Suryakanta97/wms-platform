package com.wms.putaway.model;

import com.wms.common.model.TenantAwareDocument;
import lombok.Data;
import lombok.EqualsAndHashCode;
import org.springframework.data.mongodb.core.mapping.Document;

@Data
@EqualsAndHashCode(callSuper = true)
@Document(collection = "putaway_tasks")
public class PutawayTask extends TenantAwareDocument {
    private String lpn;
    private String skuCode;
    private String sourceBin;
    private String targetBin;
    private String assignedOperator;
    private String status;
}
