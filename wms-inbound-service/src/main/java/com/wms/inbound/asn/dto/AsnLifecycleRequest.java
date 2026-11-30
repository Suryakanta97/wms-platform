package com.wms.inbound.asn.dto;

import lombok.Data;

@Data
public class AsnLifecycleRequest {
    private String carrierCode;
    private String trackingNumber;
    private String vehicleNumber;
    private String containerOrSealNumber;
    private String gateEntryId;
    private String reason;
}