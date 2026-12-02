package com.wms.inbound.workflow.dto;

import lombok.Data;

import java.util.List;

@Data
public class ValidateAsnRequest {

    private Double overDeliveryTolerancePct = 5.0;
    private Integer minRemainingShelfLifeDays = 30;
    private List<String> mandatoryLottableKeys = List.of("lottable01", "lottable03", "lottable04");
    private String validatedByOperatorId = "OP_INB_QC_01";
}