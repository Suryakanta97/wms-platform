package com.wms.picking.cartonization.model;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class CartonItemAssignment {
    private Integer orderLineNumber;
    private String skuCode;
    private String skuDescription;
    private String uom;
    private String lotNumber;
    private Double quantity;
    private Double unitWeightKg;
    private Double unitVolumeCcm;
    private Double totalWeightKg;
    private Double totalVolumeCcm;
}