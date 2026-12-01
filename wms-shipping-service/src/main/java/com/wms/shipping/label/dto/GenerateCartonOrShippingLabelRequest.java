package com.wms.shipping.label.dto;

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
public class GenerateCartonOrShippingLabelRequest {

    // CARTON_LABEL | SHIPPING_LABEL
    @Builder.Default
    private String labelType = "SHIPPING_LABEL";

    // Optional explicit templateCode; if omitted, auto-selects best tenant/carrier/customer template
    private String templateCode;

    private String orderNumber;
    private String waveNumber;
    private String packSessionNumber;
    private String customerCode;
    private String customerName;
    private String ownerCustomerCode;

    @NotBlank
    private String cartonLpn;

    private String sscc18Barcode;
    private String trackingNumber;             // Auto-generated AWB if omitted for SHIPPING_LABEL
    private String carrierCode;
    private String shippingServiceLevel;
    private String routeCode;
    private String stagingDockCode;
    private String destinationCity;
    private String destinationPostalCode;
    private String sealNumber;

    private Integer cartonSequence;
    private Integer totalCartonsInOrder;
    private Double grossWeightKg;

    private String targetPrinterId;

    @Builder.Default
    private boolean autoQueuePrint = true;

    private String operatorId;
    private Map<String, Object> extraVariables;
}