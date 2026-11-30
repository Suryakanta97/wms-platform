package com.wms.catalog.model;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class UomConversion {
    private String fromUom;            // e.g., CASE, PALLET, ROLL, CONE_BAG
    private String toUom;              // e.g., EACH, KG, METER
    private Double conversionFactor;   // e.g., 1 CASE = 24 EACH -> 24.0
    private Double weightKg;
    private Double lengthCm;
    private Double widthCm;
    private Double heightCm;
    private String barcode;            // GTIN / EAN-13 / UPC for this UOM level
}