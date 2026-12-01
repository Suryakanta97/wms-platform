package com.wms.picking.sorting.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import lombok.Data;

@Data
public class ScanSortItemRequest {

    @NotBlank
    private String operatorId;

    // RF scan of incoming picked tote/LPN from Module 15
    @NotBlank
    private String scannedSourceToteLpn;

    // RF scan of the item barcode
    @NotBlank
    private String scannedSkuCode;

    // RF scan of the target put-wall cubby / destination lane
    @NotBlank
    private String scannedChuteCode;

    @NotNull
    @Positive
    private Double sortedQty;

    // Optional outbound pack tote barcode placed in the cubby for Module 17/18 Packing
    private String outboundPackToteLpn;
}