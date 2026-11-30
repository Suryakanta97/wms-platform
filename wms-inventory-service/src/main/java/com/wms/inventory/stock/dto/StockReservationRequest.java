package com.wms.inventory.stock.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class StockReservationRequest {

    @NotBlank
    private String referenceDocumentType;      // SALES_ORDER | WAVE | KNITTING_ORDER

    @NotBlank
    private String referenceDocumentNumber;

    @NotBlank
    private String locationCode;

    @NotBlank
    private String lpn;

    @NotBlank
    private String skuCode;

    private String lotNumber;

    @NotNull
    @Positive
    private Double quantity;

    private String operatorId;
}