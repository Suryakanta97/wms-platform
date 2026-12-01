package com.wms.shipping.edi.dto;

import jakarta.validation.constraints.NotBlank;
import lombok.Data;

import java.time.Instant;

@Data
public class CarrierTrackingWebhookRequest {

    @NotBlank
    private String carrierCode;

    @NotBlank
    private String trackingNumber;

    private String shipmentNumber;

    // PICKED_UP | IN_TRANSIT | AT_DESTINATION_HUB | OUT_FOR_DELIVERY | DELIVERED | DELIVERY_EXCEPTION
    @NotBlank
    private String statusCode;

    private String statusDescription;
    private String hubLocation;
    private Instant eventTimestamp;

    // Populated when statusCode = DELIVERED
    private String podReceiverName;
    private String podDocumentUrl;
    private String remarks;
}