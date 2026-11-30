package com.wms.inbound.knitting.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import lombok.Data;

@Data
public class YarnIssueRequest {

    @NotBlank
    private String yarnSkuCode;

    @NotBlank
    private String sourceLpn;

    @NotBlank
    private String sourceLocationCode;

    private String lotNumber;

    @NotNull
    @Positive
    private Double issueQtyKg;

    @NotBlank
    private String operatorId;
}