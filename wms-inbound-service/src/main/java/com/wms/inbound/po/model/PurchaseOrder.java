package com.wms.inbound.po.model;

import com.wms.common.model.TenantAwareDocument;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import lombok.Data;
import lombok.EqualsAndHashCode;
import org.springframework.data.mongodb.core.index.CompoundIndex;
import org.springframework.data.mongodb.core.mapping.Document;

import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;

@Data
@EqualsAndHashCode(callSuper = true)
@Document(collection = "purchase_orders")
@CompoundIndex(name = "idx_tenant_wh_po", def = "{'tenantId': 1, 'warehouseId': 1, 'poNumber': 1}", unique = true)
public class PurchaseOrder extends TenantAwareDocument {

    @NotBlank
    private String poNumber;                   // e.g., PO-2026-00045

    private String poType;                     // STANDARD | SUBCONTRACT_YARN | IMPORT | STO

    @NotBlank
    private String supplierCode;               // References BusinessPartner (SUPPLIER)

    private String supplierName;

    // Optional sub-customer/brand owner inside a multi-customer 3PL warehouse
    private String ownerCustomerCode;

    private LocalDate expectedDeliveryDate;
    private String currency;                   // INR | USD | EUR
    private Double totalAmount;

    private String status;                     // DRAFT | PENDING_APPROVAL | APPROVED | PARTIALLY_RECEIVED | CLOSED | CANCELLED

    private String approvedBy;
    private Instant approvedAt;
    private String cancelReason;

    @Valid
    @NotEmpty
    private List<PurchaseOrderLine> lines;

    private Map<String, Object> customAttributes;
}