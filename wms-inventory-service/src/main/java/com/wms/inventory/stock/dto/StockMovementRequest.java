package com.wms.inventory.stock.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.time.LocalDate;
import java.util.Map;

@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class StockMovementRequest {

    // PUTAWAY | REPLENISHMENT | TRANSFER | IN_TRANSIT_DISPATCH | IN_TRANSIT_RECEIVE
    @Builder.Default
    private String movementType = "TRANSFER";

    private String referenceDocumentType;
    private String referenceDocumentNumber;

    @NotBlank
    private String skuCode;

    @NotBlank
    private String uom;

    @NotBlank
    private String lpn;

    private String lotNumber;
    private LocalDate expiryDate;

    @NotBlank
    private String fromLocationCode;

    @NotBlank
    private String toLocationCode;

    @NotNull
    @Positive
    private Double quantity;

    // Optional new LPN when splitting a partial quantity off a source pallet
    private String targetLpn;

    private String operatorId;
    private Map<String, Object> metadata;
}