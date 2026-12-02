package com.wms.inventory.kitting.dto;

import com.wms.inventory.kitting.model.KitBomComponent;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import lombok.Data;

import java.util.List;
import java.util.Map;

@Data
public class CreateKitBomRequest {

    private String bomCode;                    // Auto-generated as BOM-<UUID> if omitted

    @NotBlank
    private String kitSkuCode;

    @NotBlank
    private String kitDescription;

    private String kitUom = "KIT";
    private String ownerCustomerCode;
    private String assemblyType = "BUNDLE_KIT";
    private Double yieldQuantity = 1.0;

    private String defaultAssemblyStationCode = "KIT-STN-01";
    private Double estimatedMinutesPerKit = 5.0;
    private Double standardLaborCostPerKit = 25.0;
    private String currency = "INR";

    private boolean allowSubstituteComponents = true;
    private boolean autoDeKitAllowed = true;

    @Valid
    @NotEmpty
    private List<KitBomComponent> components;

    private Map<String, Object> customAttributes;
}