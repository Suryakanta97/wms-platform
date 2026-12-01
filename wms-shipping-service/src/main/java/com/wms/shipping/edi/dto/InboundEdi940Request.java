package com.wms.shipping.edi.dto;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import lombok.Data;

import java.time.LocalDate;
import java.util.List;
import java.util.Map;

@Data
public class InboundEdi940Request {

    @NotBlank
    private String partnerCode;

    private String isaControlNumber;
    private String stControlNumber;

    @NotBlank
    private String orderNumber;

    @NotBlank
    private String customerCode;

    private String customerName;
    private String ownerCustomerCode;
    private String carrierCode;
    private String shippingServiceLevel = "STANDARD";
    private LocalDate requestedShipDate;

    // Optional raw ANSI X12 940 message string if received from AS2/SFTP gateway
    private String rawX12Content;

    @Valid
    @NotEmpty
    private List<Edi940Line> lines;

    private Map<String, Object> customAttributes;

    @Data
    public static class Edi940Line {
        @NotNull
        private Integer lineNumber;
        @NotBlank
        private String skuCode;
        private String uom = "EACH";
        @NotNull
        @Positive
        private Double orderedQty;
        private String requestedLotNumber;
    }
}