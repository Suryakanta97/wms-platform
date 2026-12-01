package com.wms.inventory.stocktake.dto;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.util.List;

@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class ZoneSheetWorksheetView {

    private String campaignNumber;
    private String sheetNumber;
    private String zoneCode;
    private boolean blindCount;
    private boolean doubleBlindRequired;
    private String status;
    private List<WorksheetTag> tags;

    @Data
    @Builder
    @NoArgsConstructor
    @AllArgsConstructor
    public static class WorksheetTag {
        private String tagNumber;
        private String tagSource;
        private String locationCode;
        private String lpn;
        private String skuCode;
        private String uom;
        private String lotNumber;
        private String tagStatus;
        // Null when blindCount == true
        private Double expectedBookQty;
        private Double teamACountedQty;
        private Double teamBCountedQty;
        private Double recountQty;
    }
}