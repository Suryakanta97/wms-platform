package com.wms.analytics.model;

import com.wms.common.model.TenantAwareDocument;
import lombok.Data;
import lombok.EqualsAndHashCode;
import org.springframework.data.mongodb.core.mapping.Document;

@Data
@EqualsAndHashCode(callSuper = true)
@Document(collection = "billing_activities")
public class BillingActivity extends TenantAwareDocument {
    private String activityType;
    private String referenceId;
    private Integer billableUnits;
    private Double unitRate;
    private Double totalAmount;
}
