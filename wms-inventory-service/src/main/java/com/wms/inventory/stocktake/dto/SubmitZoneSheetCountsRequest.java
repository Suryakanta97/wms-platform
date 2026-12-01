package com.wms.inventory.stocktake.dto;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.PositiveOrZero;
import lombok.Data;

import java.util.List;

@Data
public class SubmitZoneSheetCountsRequest {

    @NotBlank
    private String operatorId;

    // TEAM_A (default) | TEAM_B | RECOUNT
    private String countPassType = "TEAM_A";

    @Valid
    @NotEmpty
    private List<TagCountInput> tagCounts;

    @Data
    public static class TagCountInput {

        @NotBlank
        private String tagNumber;

        @NotBlank
        private String scannedLocationCode;

        @NotBlank
        private String scannedLpn;

        @NotNull
        @PositiveOrZero
        private Double countedQty;

        private String discrepancyReasonCode;
        private String remarks;
    }
}