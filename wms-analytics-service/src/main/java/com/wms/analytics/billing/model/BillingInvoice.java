package com.wms.analytics.billing.model;

import com.wms.common.model.TenantAwareDocument;
import jakarta.validation.constraints.NotBlank;
import lombok.Data;
import lombok.EqualsAndHashCode;
import org.springframework.data.mongodb.core.index.CompoundIndex;
import org.springframework.data.mongodb.core.mapping.Document;

import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

@Data
@EqualsAndHashCode(callSuper = true)
@Document(collection = "billing_invoices")
@CompoundIndex(name = "idx_tenant_wh_inv_no", def = "{'tenantId': 1, 'warehouseId': 1, 'invoiceNumber': 1}", unique = true)
@CompoundIndex(name = "idx_tenant_wh_inv_status", def = "{'tenantId': 1, 'warehouseId': 1, 'status': 1}")
public class BillingInvoice extends TenantAwareDocument {

    @NotBlank
    private String invoiceNumber;              // e.g., INV-3PL-2026-0001

    private String rateCardCode;
    private String ownerCustomerCode;
    private String customerName;

    private LocalDate periodStartDate;
    private LocalDate periodEndDate;
    private LocalDate invoiceDate;
    private LocalDate dueDate;

    private String currency = "INR";
    private Double taxRatePct = 18.0;

    // Consolidated Financial Totals
    private Double activitySubtotalAmount = 0.0;
    private Double minimumGuaranteeTopUpAmount = 0.0;
    private Double taxableSubtotalAmount = 0.0;
    private Double totalTaxAmount = 0.0;
    private Double grandTotalAmount = 0.0;

    // Internal Cost & Margin Summary
    private Double totalInternalCostAmount = 0.0;
    private Double netGrossMarginAmount = 0.0;
    private Double grossMarginPct = 0.0;

    private Integer totalMeteredActivitiesCount = 0;
    private List<BillingInvoiceLine> lines = new ArrayList<>();

    // Lifecycle & Audit Trail
    private String generatedByOperatorId;
    private String approvedByControllerId;
    private Instant approvedAt;
    private Instant issuedAt;
    private Instant paidAt;
    private String paymentReference;

    // DRAFT -> APPROVED -> ISSUED -> PAID | VOIDED
    private String status;

    private String remarks;

    private Map<String, Object> customAttributes;
}