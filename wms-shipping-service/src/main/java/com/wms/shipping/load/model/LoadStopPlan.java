package com.wms.shipping.load.model;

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
public class LoadStopPlan {

    private Integer stopSequence;              // 1 = First drop off truck, N = Last drop off truck
    private String customerCode;
    private String customerName;
    private String destinationCity;
    private String destinationPostalCode;

    @Builder.Default
    private List<String> orderNumbers = new ArrayList<>();

    private Integer handlingUnitCount;
    private Double stopWeightKg;
    private Double stopVolumeCbm;
}

