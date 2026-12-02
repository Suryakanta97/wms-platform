package com.wms.picking.wcs.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import lombok.Data;

@Data
public class TriggerLightWallRequest {

    // PICK_TO_LIGHT | PUT_TO_LIGHT | REPLENISH_TO_LIGHT | EXCEPTION_ALERT
    private String lightMode = "PUT_TO_LIGHT";

    @NotBlank
    private String wallControllerCode;

    @NotBlank
    private String baySlotAddress;

    private String referenceDocumentNumber;
    private String orderNumber;
    private String skuCode;
    private String itemBarcode;

    // GREEN | BLUE | AMBER | RED | WHITE
    private String ledColor = "GREEN";
    private String blinkPattern = "SOLID";

    @NotNull
    @Positive
    private Integer displayQuantity;

    private String operatorId = "OP_SORT_01";
}