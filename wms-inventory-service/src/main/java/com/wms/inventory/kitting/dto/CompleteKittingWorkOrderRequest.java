package com.wms.inventory.kitting.dto;

import jakarta.validation.constraints.NotBlank;
import lombok.Data;

import java.util.List;

@Data
public class CompleteKittingWorkOrderRequest {

    @NotBlank
    private String operatorId;

    // Optional actual good kits produced (defaults to plannedKitQuantity)
    private Double actualGoodKitQuantity;
    private Double scrapKitQuantity = 0.0;

    private String targetOutputLocationCode;
    private String outputKitLpn;

    // Optional per-component damage overrides during DEKIT_DISASSEMBLY
    private List<DeKitComponentRecoveryInput> deKitRecoveries;

    private String remarks;

    @Data
    public static class DeKitComponentRecoveryInput {
        private Integer lineNumber;
        private Double recoveredGoodQty;
        private Double recoveredDamagedQty = 0.0;
    }
}