package com.wms.shipping.dispatch.model;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class DispatchValidationCheck {

    // LOADING_SEAL_VERIFIED | LABELS_GENERATED | COMPLIANCE_DOCS_VERIFIED | NO_UNRESOLVED_EXCEPTIONS
    private String checkCode;
    private String description;
    private boolean passed;
    private boolean mandatory;
    private String details;
}