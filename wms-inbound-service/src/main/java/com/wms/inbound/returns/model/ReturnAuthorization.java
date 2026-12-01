package com.wms.inbound.returns.model;

import com.wms.common.model.TenantAwareDocument;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import lombok.Data;
import lombok.EqualsAndHashCode;
import org.springframework.data.mongodb.core.index.CompoundIndex;
import org.springframework.data.mongodb.core.mapping.Document;

import java.time.Instant;
import java.util.List;
import java.util.Map;

@Data
@EqualsAndHashCode(callSuper = true)
@Document(collection = "return_authorizations")
@CompoundIndex(name = "idx_tenant_wh_rma_no", def = "{'tenantId': 1, 'warehouseId': 1, 'rmaNumber': 1}", unique = true)
@CompoundIndex(name = "idx_tenant_wh_rma_status", def = "{'tenantId': 1, 'warehouseId': 1, 'status': 1}")
@CompoundIndex(name = "idx_tenant_wh_rma_order", def = "{'tenantId': 1, 'warehouseId': 1, 'originalOrderNumber': 1}")
public class ReturnAuthorization extends TenantAwareDocument {

    @NotBlank
    private String rmaNumber;                  // e.g., RMA-2026-5001

    // CUSTOMER_RMA | CARRIER_REFUSAL_RTO | STORE_RETURN | WARRANTY_RETURN
    @NotBlank
    private String returnType;

    // Upstream Outbound Order / Shipment References (Modules 12 & 23)
    private String originalOrderNumber;
    private String originalShipmentNumber;
    private String originalTrackingNumber;

    @NotBlank
    private String customerCode;

    private String customerName;
    private String ownerCustomerCode;          // Sub-customer/brand owner inside a shared 3PL warehouse

    // Return Transit & Dock Location
    private String returnCarrierCode;
    private String returnTrackingNumber;
    private String returnsDockLocationCode;    // e.g., STAGE-RMA-01

    // Quantity & Disposition Totals
    private Double totalAuthorizedQty = 0.0;
    private Double totalReceivedQty = 0.0;
    private Double totalRestockedQty = 0.0;
    private Double totalQuarantinedQty = 0.0;
    private Double totalScrappedQty = 0.0;
    private Double totalVendorReturnQty = 0.0;

    // Financial Credit Summary
    private String currency = "INR";
    private Double totalGrossRefundAmount = 0.0;
    private Double totalRestockingFee = 0.0;
    private Double totalNetCreditAmount = 0.0;
    private boolean creditMemoApproved = false;
    private String creditMemoReference;

    // Operators & Timestamps
    private String receivedByOperatorId;
    private Instant receivedAt;
    private String inspectedByOperatorId;
    private Instant dispositionedAt;
    private Instant closedAt;

    // AUTHORIZED -> PARTIALLY_RECEIVED -> RECEIVED -> DISPOSITIONED -> CLOSED | CANCELLED
    private String status;

    private String cancelReason;

    @Valid
    @NotEmpty
    private List<ReturnLineItem> lines;

    private Map<String, Object> customAttributes;
}