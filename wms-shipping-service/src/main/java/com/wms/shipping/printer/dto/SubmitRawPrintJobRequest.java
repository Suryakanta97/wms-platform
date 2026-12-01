package com.wms.shipping.printer.dto;

import jakarta.validation.constraints.NotBlank;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.util.Map;

@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class SubmitRawPrintJobRequest {

    // Optional Module 19 labelNumber; if supplied without rawPrintPayload, fetches ZPL from ShippingLabelRepository
    private String labelNumber;
    private String labelType = "SHIPPING_LABEL";
    private String orderNumber;
    private String targetLpn;

    // Workstation or explicit target printer code
    private String sourceStationCode;
    private String targetPrinterCode;

    private String formatLanguage = "ZPL";
    private Integer copies = 1;

    // Optional raw ZPL II / EPL payload (required if labelNumber is not provided)
    private String rawPrintPayload;

    private String operatorId = "OP_PRINT_01";
    private Map<String, Object> metadata;
}