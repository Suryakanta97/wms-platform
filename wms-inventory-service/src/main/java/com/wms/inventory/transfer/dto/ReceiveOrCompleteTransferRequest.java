package com.wms.inventory.transfer.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.PositiveOrZero;
import lombok.Data;

import java.util.List;

@Data
public class ReceiveOrCompleteTransferRequest {

    @NotBlank
    private String operatorId;

    // Optional line-level scan & receipt overrides (if omitted, confirms full requested/dispatched quantities)
    private List<LineConfirmationInput> lineConfirmations;

    @Data
    public static class LineConfirmationInput {

        @NotNull
        private Integer lineNumber;

        // RF barcode scan verification of destination bin
        private String scannedDestinationLocationCode;
        private String targetLpn;

        @PositiveOrZero
        private Double receivedGoodQty;

        @PositiveOrZero
        private Double receivedDamagedQty = 0.0;

        private String discrepancyReason;
    }
}