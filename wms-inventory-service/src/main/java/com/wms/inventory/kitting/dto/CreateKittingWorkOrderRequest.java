package com.wms.inventory.kitting.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import lombok.Data;

import java.util.Map;

@Data
public class CreateKittingWorkOrderRequest {

    private String workOrderNumber;            // Auto-generated as KWO-<UUID> if omitted

    // KIT_ASSEMBLY (default) | DEKIT_DISASSEMBLY
    private String workOrderType = "KIT_ASSEMBLY";

    // Either bomCode or kitSkuCode must be supplied
    private String bomCode;
    private String kitSkuCode;

    @NotNull
    @Positive
    private Double plannedKitQuantity;

    private String linkedSalesOrderNumber;
    private String priority = "NORMAL";

    private String assemblyStationCode;
    private String targetOutputLocationCode = "STAGE-KIT-01";
    private String outputKitLpn;               // Auto-generated as LPN-KIT-... if omitted
    private String outputKitLotNumber;
    private boolean triggerPutawayTask = true;

    // Optional explicit source coordinates for DEKIT_DISASSEMBLY (auto-located from inventory if omitted)
    private String sourceKitLocationCode;
    private String sourceKitLpn;
    private String sourceKitLotNumber;

    private String operatorId = "OP_KIT_01";
    private String assignedOperatorId;
    private String remarks;
    private Map<String, Object> customAttributes;
}