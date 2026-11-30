package com.wms.inbound.qc.dto;

import com.wms.inbound.qc.model.QcCheckParameter;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.PositiveOrZero;
import lombok.Data;

import java.util.List;
import java.util.Map;

@Data
public class QcDecisionRequest {

    @NotBlank
    private String inspectorId;

    // PASSED | PARTIAL_PASS | REJECTED | ON_HOLD
    @NotBlank
    private String decision;

    @PositiveOrZero
    private Double inspectedSampleQty;

    @NotNull
    @PositiveOrZero
    private Double acceptedQty;

    @NotNull
    @PositiveOrZero
    private Double rejectedQty;

    private String quarantineLocationCode;
    private String rejectionReasonCode;
    private String remarks;

    @Valid
    private List<QcCheckParameter> checkParameters;

    private Map<String, Object> customAttributes;
}