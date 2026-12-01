package com.wms.inventory.transfer.model;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.time.Instant;
import java.time.LocalDate;

@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class StockTransferLine {

    @NotNull
    private Integer lineNumber;

    @NotBlank
    private String skuCode;

    private String skuDescription;

    @NotBlank
    private String uom;                        // EACH | CASE | KG | METER | ROLL

    @NotBlank
    private String sourceLocationCode;         // Origin bin

    @NotBlank
    private String sourceLpn;                  // Origin pallet/roll/tote LPN

    // Optional new LPN when splitting a partial quantity off a source pallet onto a new LPN
    private String targetLpn;

    private String lotNumber;
    private LocalDate expiryDate;

    @NotBlank
    private String destinationLocationCode;    // Target bin (or receiving dock in destination warehouse)

    @NotNull
    @Positive
    private Double requestedQty;

    @Builder.Default
    private Double dispatchedQty = 0.0;

    @Builder.Default
    private Double receivedGoodQty = 0.0;

    @Builder.Default
    private Double receivedDamagedQty = 0.0;

    private String discrepancyReason;

    // PENDING -> IN_TRANSIT -> COMPLETED | DISCREPANCY | CANCELLED
    @Builder.Default
    private String lineStatus = "PENDING";

    private Instant completedAt;
}