package com.wms.analytics.ai.dto;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.PositiveOrZero;
import lombok.Data;

import java.time.LocalDate;
import java.util.List;

@Data
public class IngestDemandHistoryRequest {

    @Valid
    @NotEmpty
    private List<DemandDataPoint> observations;

    @Data
    public static class DemandDataPoint {
        @NotBlank
        private String skuCode;
        private String skuDescription;
        private String ownerCustomerCode;

        @NotNull
        private LocalDate demandDate;

        @PositiveOrZero
        private Double orderedUnits = 0.0;

        @PositiveOrZero
        private Double pickedUnits = 0.0;

        @PositiveOrZero
        private Double backorderedUnits = 0.0;

        private Long orderLinesCount = 1L;
        private Long shortPickIncidents = 0L;
    }
}