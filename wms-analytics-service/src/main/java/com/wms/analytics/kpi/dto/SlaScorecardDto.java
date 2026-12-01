package com.wms.analytics.kpi.dto;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class SlaScorecardDto {

    // Order Fulfillment & SLA Compliance
    private int totalTrackedOrders;
    private int shippedOrdersCount;
    private int openOrdersCount;
    private int onHoldOrdersCount;
    private int backorderedOrdersCount;
    private int slaBreachedOpenOrdersCount;
    private double onTimeSlaCompliancePct;
    private double orderFillRatePct;

    // Quality, Picking & Inventory Accuracy KPIs
    private double qcFirstPassYieldPct;
    private double pickAccuracyPct;
    private double inventoryAccuracyPct;
    private int loadingMisloadsPrevented;
    private int returnRateBasisPoints;
}