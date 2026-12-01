package com.wms.shipping.label.dto;

import jakarta.validation.constraints.NotEmpty;
import lombok.Data;

import java.util.List;
import java.util.Map;

@Data
public class GeneratePalletLabelRequest {

    // Optional custom Pallet LPN; auto-generated as PLT-<UUID> if omitted
    private String palletLpn;
    private String templateCode;

    private String orderNumber;
    private String waveNumber;
    private String customerCode;
    private String customerName;
    private String ownerCustomerCode;

    @NotEmpty
    private List<String> childCartonLpns;

    private String carrierCode;
    private String routeCode;
    private String stagingDockCode;
    private Double totalPalletGrossWeightKg;

    private String targetPrinterId = "ZEBRA-DOCK-01";
    private boolean autoQueuePrint = true;
    private String operatorId = "OP_STAGE_01";

    private Map<String, Object> extraVariables;
}