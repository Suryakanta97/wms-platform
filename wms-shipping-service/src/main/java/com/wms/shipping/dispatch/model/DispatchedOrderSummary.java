package com.wms.shipping.dispatch.model;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.util.ArrayList;
import java.util.List;

@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class DispatchedOrderSummary {

    private String orderNumber;
    private String customerCode;
    private String customerName;
    private Integer cartonCount;
    private Double totalWeightKg;

    @Builder.Default
    private List<String> handlingUnitLpns = new ArrayList<>();

    @Builder.Default
    private List<String> trackingNumbers = new ArrayList<>();
}