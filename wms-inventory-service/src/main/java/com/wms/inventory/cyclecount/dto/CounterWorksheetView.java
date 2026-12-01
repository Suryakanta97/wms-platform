package com.wms.inventory.cyclecount.dto;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.util.List;

@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class CounterWorksheetView {

    private String countNumber;
    private String countType;
    private boolean blindCount;
    private String status;
    private List<WorksheetLine> lines;

    @Data
    @Builder
    @NoArgsConstructor
    @AllArgsConstructor
    public static class WorksheetLine {
        private Integer lineNumber;
        private String locationCode;
        private String lpn;
        private String skuCode;
        private String uom;
        private String lotNumber;
        private String lineStatus;
        // Null when blindCount == true; populated only when blindCount == false
        private Double expectedBookQty;
        private Double recordedCountQty;
    }
}