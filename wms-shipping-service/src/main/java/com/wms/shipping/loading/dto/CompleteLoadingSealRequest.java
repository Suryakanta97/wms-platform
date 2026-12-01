package com.wms.shipping.loading.dto;

import jakarta.validation.constraints.NotBlank;
import lombok.Data;

@Data
public class CompleteLoadingSealRequest {

    @NotBlank
    private String operatorId;

    // Physical tamper-evident trailer door seal barcode
    @NotBlank
    private String trailerSealNumber;

    private String sealVerificationRemarks;

    // Must be true if finalizing a load with un-scanned/short-loaded units
    private boolean allowShortLoadClose = false;
}