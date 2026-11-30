package com.wms.inbound.knitting.model;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.time.Instant;

@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class YarnIssueRecord {

    private String issueNumber;                // e.g., YISS-2026-0012
    private String yarnSkuCode;
    private String sourceLpn;                  // Warehouse yarn pallet/bag LPN
    private String sourceLocationCode;         // e.g., Z02-A01-R01-B01
    private String targetMachineOrVendorCode;  // e.g., CIRC-KNIT-M04 or VENDOR-KNIT-02
    private String lotNumber;
    private Double issuedQtyKg;
    private String issuedByOperatorId;
    private Instant issuedAt;
}