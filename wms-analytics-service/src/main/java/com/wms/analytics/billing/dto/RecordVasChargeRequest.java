package com.wms.analytics.billing.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import lombok.Data;

import java.time.LocalDate;
import java.util.Map;

@Data
public class RecordVasChargeRequest {

    private String ownerCustomerCode;

    @NotBlank
    private String serviceSubCode;             // e.g., SHRINK_WRAP | BARCODE_STICKER | KITTING_ASSEMBLY | GARMENT_TAGGING

    @NotBlank
    private String description;

    @NotNull
    @Positive
    private Double quantity;

    private String billingUom = "UNIT";

    // Optional explicit rate override (if omitted, looks up VAS_SERVICE rate from active BillingRateCard)
    private Double overrideUnitRate;
    private Double overrideInternalUnitCost;

    private String referenceDocumentType = "VAS_WORK_ORDER";
    private String referenceDocumentNumber;
    private String skuCode;
    private String lpn;

    private LocalDate activityDate;
    private String operatorId = "OP_VAS_01";
    private Map<String, Object> metadata;
}