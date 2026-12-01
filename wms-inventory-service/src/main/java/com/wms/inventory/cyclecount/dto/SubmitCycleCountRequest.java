package com.wms.inventory.cyclecount.dto;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.PositiveOrZero;
import lombok.Data;

import java.util.List;

@Data
public class SubmitCycleCountRequest {

    @NotBlank
    private String operatorId;

    // Set true when submitting Pass-2 recount quantities
    private boolean recountPass = false;

    @Valid
    @NotEmpty
    private List<LineCountSubmission> counts;

    @Data
    public static class LineCountSubmission {

        @NotNull
        private Integer lineNumber;

        // RF barcode scan verification of bin & LPN during count
        @NotBlank
        private String scannedLocationCode;

        @NotBlank
        private String scannedLpn;

        @NotNull
        @PositiveOrZero
        private Double countedQty;

        private String varianceReasonCode;
        private String remarks;
    }
}