package com.wms.putaway.directed.dto;

import jakarta.validation.constraints.NotBlank;
import lombok.Data;

@Data
public class CompletePutawayRequest {

    @NotBlank
    private String operatorId;

    // RF barcode scan verification of the LPN being placed
    @NotBlank
    private String scannedLpn;

    // RF barcode scan of the destination bin
    @NotBlank
    private String scannedBinCode;

    // Mandatory if operator places LPN in a different bin than recommendedBinCode
    private String overrideReason;
}