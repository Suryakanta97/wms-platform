package com.wms.picking.packing.model;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;

@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class PackedLineDetail {

    private Integer orderLineNumber;
    private String skuCode;
    private String skuDescription;
    private String uom;
    private String lotNumber;
    private Double packedQty;
    private Double lineWeightKg;

    // Optional serial numbers captured during high-value / electronics / pharma packing
    @Builder.Default
    private List<String> serialNumbers = new ArrayList<>();

    private String sourceToteLpn;
    private String packedByOperatorId;
    private Instant packedAt;
}