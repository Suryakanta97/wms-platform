package com.wms.inbound.returns.dto;

import com.wms.inbound.returns.model.ReturnLineItem;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import lombok.Data;

import java.util.List;
import java.util.Map;

@Data
public class CreateRmaRequest {

    // Optional; auto-generated as RMA-<UUID> if omitted
    private String rmaNumber;

    // CUSTOMER_RMA | CARRIER_REFUSAL_RTO | STORE_RETURN | WARRANTY_RETURN
    private String returnType = "CUSTOMER_RMA";

    private String originalOrderNumber;
    private String originalShipmentNumber;
    private String originalTrackingNumber;

    @NotBlank
    private String customerCode;

    private String customerName;
    private String ownerCustomerCode;

    private String returnCarrierCode;
    private String returnTrackingNumber;
    private String returnsDockLocationCode = "STAGE-RMA-01";

    private String currency = "INR";

    @Valid
    @NotEmpty
    private List<ReturnLineItem> lines;

    private Map<String, Object> customAttributes;
}