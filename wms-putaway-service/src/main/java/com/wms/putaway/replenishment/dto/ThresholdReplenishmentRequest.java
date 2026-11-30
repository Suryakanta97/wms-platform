package com.wms.putaway.replenishment.dto;

import jakarta.validation.constraints.NotBlank;
import lombok.Data;

@Data
public class ThresholdReplenishmentRequest {

    @NotBlank
    private String skuCode;

    @NotBlank
    private String destinationPickLocationCode;

    // Optional overrides; if null, fetched automatically from SKU Master (wms-catalog-service)
    private Double minPickFaceQty;
    private Double maxPickFaceQty;

    // FEFO | FIFO
    private String allocationStrategy = "FEFO";

    // Target LPN in forward pick bin (defaults to "LOOSE" for piece/case pick faces, or null to keep pallet LPN)
    private String targetLpn = "LOOSE";

    private String ownerCustomerCode;
}