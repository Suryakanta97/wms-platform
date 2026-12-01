package com.wms.analytics.labor.dto;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.time.Instant;
import java.time.LocalDate;
import java.util.List;

@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class ShiftCapacityForecastDto {

    private String tenantId;
    private String warehouseId;
    private LocalDate forecastDate;
    private Instant generatedAt;

    private int totalScheduledOperators;
    private int activeClockedInOperators;
    private int operatorsOnBreakOrIndirect;

    private double totalEstimatedBacklogHours;
    private double totalRemainingShiftCapacityHours;
    private String overallStaffingStatus;      // BALANCED | UNDERSTAFFED_CRITICAL | SURPLUS_CAPACITY

    private List<AreaWorkloadSummary> areaBreakdown;

    @Data
    @Builder
    @NoArgsConstructor
    @AllArgsConstructor
    public static class AreaWorkloadSummary {
        private String functionalArea;
        private int openBacklogTasks;
        private double targetTasksPerHour;
        private double estimatedBacklogHours;
        private int clockedInOperators;
        private int recommendedOperators;
        private int staffingVariance;          // clockedInOperators - recommendedOperators
        private String status;                 // BALANCED | SHORT_STAFFED | SURPLUS
    }
}