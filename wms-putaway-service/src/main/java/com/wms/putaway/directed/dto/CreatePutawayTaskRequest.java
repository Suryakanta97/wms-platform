package com.wms.putaway.directed.dto;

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
public class CreatePutawayTaskRequest {

    // Optional; auto-generated as PUT-<UUID> if omitted
    private String taskNumber;

    // INBOUND_RECEIPT | QC_RELEASE | KNITTING_ROLL | CROSS_DOCK
    @Builder.Default
    private String putawayType = "INBOUND_RECEIPT";

    private String sourceDocumentType;
    private String sourceDocumentNumber;
    private String ownerCustomerCode;

    @NotBlank
    private String lpn;

    @NotBlank
    private String skuCode;

    private String skuDescription;

    @NotBlank
    private String uom;

    @NotNull
    @Positive
    private Double quantity;

    private String lotNumber;
    private LocalDate expiryDate;
    private String storageClass;
    private String velocityClass;

    @NotBlank
    private String sourceLocationCode;

    // Optional manual bin override at creation; if null, Rules Engine determines target zone/bin
    private String preferredBinCode;

    @Builder.Default
    private String priority = "NORMAL";

    private String assignedOperatorId;

    private Map<String, Object> customAttributes;
}