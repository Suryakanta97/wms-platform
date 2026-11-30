package com.wms.putaway.replenishment.dto;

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
public class CreateReplenishmentRequest {

    private String taskNumber;

    // WAVE_DEMAND | EMERGENCY_SHORT_PICK | MANUAL
    @Builder.Default
    private String replenishmentType = "MANUAL";

    private String triggerReferenceNumber;
    private String ownerCustomerCode;

    @NotBlank
    private String skuCode;

    private String skuDescription;

    @NotBlank
    private String uom;

    // FEFO | FIFO (used when sourceLocationCode / sourceLpn are omitted for auto-sourcing)
    @Builder.Default
    private String allocationStrategy = "FEFO";

    // Optional: if omitted, service auto-selects best reserve bin & LPN from wms-inventory-service
    private String sourceLocationCode;
    private String sourceLpn;
    private String lotNumber;
    private LocalDate expiryDate;

    @NotBlank
    private String destinationPickLocationCode;

    // Optional target LPN at pick-face (e.g., "LOOSE" when breaking a bulk pallet into a pick bin)
    private String targetLpn;

    @NotNull
    @Positive
    private Double requestedQty;

    @Builder.Default
    private String priority = "HIGH";

    private String assignedOperatorId;

    private Map<String, Object> customAttributes;
}