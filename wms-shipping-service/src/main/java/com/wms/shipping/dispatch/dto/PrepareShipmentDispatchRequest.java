package com.wms.shipping.dispatch.dto;

import jakarta.validation.constraints.NotBlank;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.util.Map;

@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class PrepareShipmentDispatchRequest {

    private String shipmentNumber;

    @NotBlank
    private String loadNumber;

    // Regulatory / Transport documents verified before release
    private String eWayBillNumber;
    private String commercialInvoiceNumber;
    private String proNumber;

    // Customer-specific compliance toggles
    @Builder.Default
    private boolean requireAllUnitsLabeled = true;

    @Builder.Default
    private boolean requireEWayBill = false;

    @Builder.Default
    private String operatorId = "DISPATCH_CLERK";

    private Map<String, Object> customAttributes;
}