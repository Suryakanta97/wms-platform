package com.wms.analytics.billing.model;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class BillingInvoiceLine {

    private Integer lineNumber;
    private String activityType;
    private String serviceSubCode;
    private String description;
    private String billingUom;

    private Double totalQuantity;
    private Double unitRate;
    private Double lineAmount;
    private Double taxAmount;
    private Double totalLineAmountWithTax;

    private Integer activityRecordCount;
}