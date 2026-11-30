package com.wms.inbound.knitting.dto;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import lombok.Data;

import java.util.List;

@Data
public class ProduceRollsRequest {

    private String machineCode;
    private String shiftCode;                  // SHIFT_A | SHIFT_B | SHIFT_C

    @NotBlank
    private String operatorId;

    private String fabricLotNumber;
    private String stagingLocationCode = "KNIT-OUT-STAGE-01";

    // Customer-specific policy: route knitted rolls to QC_HOLD (Module 07) vs READY_FOR_PUTAWAY (Module 09)
    private boolean qcRequired = true;

    @Valid
    @NotEmpty
    private List<RollProductionItem> rolls;
}