package com.wms.shipping.dispatch.dto;

import jakarta.validation.constraints.NotBlank;
import lombok.Data;

@Data
public class ReleaseAndDispatchRequest {

    @NotBlank
    private String operatorId;

    // Optional final confirmation scan of physical trailer seal at dispatch desk
    private String confirmTrailerSealNumber;

    private String eWayBillNumber;
    private String commercialInvoiceNumber;
    private String proNumber;

    // Supervisor override if a non-critical validation warning needs to be bypassed
    private boolean supervisorOverrideValidation = false;
    private String overrideReason;
}