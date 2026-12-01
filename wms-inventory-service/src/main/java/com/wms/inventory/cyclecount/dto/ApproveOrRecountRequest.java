package com.wms.inventory.cyclecount.dto;

import jakarta.validation.constraints.NotBlank;
import lombok.Data;

import java.util.List;

@Data
public class ApproveOrRecountRequest {

    @NotBlank
    private String supervisorId;

    // APPROVE_AND_POST | REQUEST_RECOUNT | REJECT_VARIANCE
    @NotBlank
    private String decision;

    // Optional subset of lineNumbers to recount (if omitted on REQUEST_RECOUNT, all discrepancy lines recount)
    private List<Integer> lineNumbersToRecount;

    private String recountAssignedOperatorId;
    private String remarks;
}