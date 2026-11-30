package com.wms.inbound.qc.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Positive;
import lombok.Data;

import java.util.Map;

@Data
public class CreateInspectionRequest {

    @NotBlank
    private String inspectionNumber;

    // INBOUND_RECEIPT (default) | IN_WAREHOUSE_HOLD | RMA_RETURN
    private String inspectionType = "INBOUND_RECEIPT";

    // When grnNumber + lpn are provided, SKU, UOM, lot, qty, and location auto-populate from the GRN
    private String grnNumber;

    @NotBlank
    private String lpn;

    // Required only when creating an ad-hoc IN_WAREHOUSE_HOLD without a GRN
    private String skuCode;
    private String uom;
    private String lotNumber;

    @Positive
    private Double totalLotQty;

    // Customer-specific sampling percentage (e.g., 10.0 = 10% sample; defaults to 100% if omitted)
    private Double samplingPercent = 100.0;

    private String currentLocationCode;
    private String ownerCustomerCode;
    private String remarks;

    private Map<String, Object> customAttributes;
}