package com.wms.analytics.billing.model;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.PositiveOrZero;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class BillingRateRule {

    // INBOUND_RECEIVING | QC_INSPECTION | PUTAWAY_HANDLING | STORAGE_DAILY |
    // ORDER_PROCESSING | PICKING_HANDLING | PACKING_CARTON | LABEL_PRINTING |
    // DISPATCH_LOAD | RMA_PROCESSING | VAS_SERVICE
    @NotBlank
    private String activityType;

    // Optional sub-code for VAS or specific handling (e.g., SHRINK_WRAP, BARCODE_STICKER, COLD_STORAGE)
    private String serviceSubCode;

    @NotBlank
    private String description;

    // UNIT | CASE | PALLET | LPN | BIN_DAY | PALLET_DAY | ORDER | CARTON | LABEL | LOAD | HOUR
    @NotBlank
    private String billingUom;

    @NotNull
    @PositiveOrZero
    private Double unitRate;

    // Internal warehouse operational cost per unit for gross margin & profitability tracking
    @PositiveOrZero
    private Double internalCostRate = 0.0;

    // Optional free storage grace days before daily storage rent starts accruing
    @PositiveOrZero
    private Integer freeStorageDays = 0;

    private boolean active = true;
}