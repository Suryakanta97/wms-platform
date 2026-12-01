package com.wms.shipping.edi.model;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.time.Instant;

@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class CarrierTrackingMilestone {

    // MANIFESTED | PICKED_UP | IN_TRANSIT | AT_DESTINATION_HUB | OUT_FOR_DELIVERY | DELIVERED | DELIVERY_EXCEPTION
    private String statusCode;
    private String statusDescription;
    private String hubLocation;
    private Instant eventTimestamp;
    private String podReceiverName;
    private String remarks;
}