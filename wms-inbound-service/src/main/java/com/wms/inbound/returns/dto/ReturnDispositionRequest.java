package com.wms.inbound.returns.dto;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.PositiveOrZero;
import lombok.Data;

import java.util.List;

@Data
public class ReturnDispositionRequest {

    @NotBlank
    private String inspectorId;

    @Valid
    @NotEmpty
    private List<LineDispositionDecision> decisions;

    @Data
    public static class LineDispositionDecision {

        @NotNull
        private Integer lineNumber;

        // GRADE_A_SEALED | GRADE_B_OPEN_BOX | GRADE_C_DAMAGED | DEFECTIVE | CONTAMINATED
        @NotBlank
        private String conditionGrade;

        @NotNull
        @PositiveOrZero
        private Double restockQty;

        @NotNull
        @PositiveOrZero
        private Double refurbishOrHoldQty;

        @NotNull
        @PositiveOrZero
        private Double scrapQty;

        @NotNull
        @PositiveOrZero
        private Double vendorReturnQty;

        // Optional restocking fee percentage (e.g., 10.0 for 10% deduction on customer remorse returns)
        @PositiveOrZero
        private Double restockingFeePercent = 0.0;

        // If true and refurbishOrHoldQty > 0, automatically creates a QualityInspection in Module 07
        private boolean createDeepQcInspection = false;

        private String remarks;
    }
}