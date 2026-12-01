package com.wms.inbound.returns.dto;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import lombok.Data;

import java.util.List;

@Data
public class ReceiveReturnRequest {

    @NotBlank
    private String operatorId;

    private String returnsDockLocationCode;
    private String returnTrackingNumber;

    @Valid
    @NotEmpty
    private List<ReceivedReturnLineInput> lines;

    @Data
    public static class ReceivedReturnLineInput {

        @NotNull
        private Integer lineNumber;

        @NotNull
        @Positive
        private Double receivedQty;

        // Optional custom LPN label scanned at dock; auto-generated as LPN-RMA-... if omitted
        private String returnLpn;

        private String lotNumber;
        private List<String> serialNumbers;
    }
}