package com.wms.order.sales.dto;

import lombok.Data;

import java.time.Instant;

@Data
public class UpdateOrderRoutingAndHoldRequest {
    private String priority;                   // SAME_DAY | URGENT | HIGH | NORMAL
    private Instant slaCutoffAt;
    private String carrierCode;
    private String shippingServiceLevel;
    private String routeCode;
    private String holdReason;                 // Populated when placing order ON_HOLD
    private String operatorId;
}