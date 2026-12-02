package com.wms.order.orchestration.dto;

import jakarta.validation.constraints.NotBlank;
import lombok.Data;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

@Data
public class UpsertStorerPolicyRequest {

    @NotBlank
    private String ownerCustomerCode;          // Storer

    private String skuCode = "*";              // "*" for Storer default, or specific SKU code
    private String policyName;

    private boolean skuLevelRuleOverrideEnabled = true;
    private boolean requireSkuActiveForBuild = true;
    private boolean requireInventoryPresentForBuild = true;
    private boolean allowPartialWaveBuild = false;
    private Integer minRemainingShelfLifeDays = 15;
    private List<String> allowedSourceZones = new ArrayList<>();

    private List<String> mandatoryLottables = List.of("lottable01");
    private Map<String, String> requiredLottableValues;
    private boolean strictLottableOrderMatch = true;

    // FEFO | FIFO | LIFO | STRICT_LOTTABLE
    private String allocationStrategy = "FEFO";

    // AUTOMATED | MANUAL
    private String allocationMode = "AUTOMATED";

    private boolean autoReleaseToPickingAfterAllocation = true;
    private boolean autoGeneratePickSlip = true;
}