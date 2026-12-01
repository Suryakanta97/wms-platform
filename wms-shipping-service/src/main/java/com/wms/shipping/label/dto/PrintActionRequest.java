package com.wms.shipping.label.dto;

import lombok.Data;

@Data
public class PrintActionRequest {
    private String operatorId = "OP_PRINT_01";
    private String targetPrinterId;
    private String reason;
}