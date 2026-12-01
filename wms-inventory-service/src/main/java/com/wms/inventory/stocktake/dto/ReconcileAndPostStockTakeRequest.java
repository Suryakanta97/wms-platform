package com.wms.inventory.stocktake.dto;

import jakarta.validation.constraints.NotBlank;
import lombok.Data;

import java.util.List;

@Data
public class ReconcileAndPostStockTakeRequest {

    @NotBlank
    private String controllerId;

    // REQUEST_RECOUNT | POST_ADJUSTMENTS_TO_LEDGER | CLOSE_WITHOUT_ADJUSTMENTS
    @NotBlank
    private String action;

    // Optional list of tagNumbers to send back for recount when action = REQUEST_RECOUNT
    private List<String> tagNumbersToRecount;

    // Must be true to post a campaign where some zone sheets are not yet 100% counted
    private boolean allowPartialCampaignClose = false;

    private String signOffRemarks;
}