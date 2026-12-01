package com.wms.analytics.billing.dto;

import jakarta.validation.constraints.NotNull;
import lombok.Data;

import java.time.LocalDate;
import java.util.Map;

@Data
public class GenerateInvoiceRequest {

    private String invoiceNumber;              // Auto-generated as INV-3PL-<UUID> if omitted
    private String ownerCustomerCode;
    private String customerName;

    @NotNull
    private LocalDate periodStartDate;

    @NotNull
    private LocalDate periodEndDate;

    private boolean applyMinimumMonthlyGuarantee = true;
    private String operatorId = "BILLING_CLERK_01";
    private String remarks;
    private Map<String, Object> customAttributes;
}